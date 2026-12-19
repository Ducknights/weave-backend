# ws-service 拆分方案（v2：上行改走 HTTP）

> **命名变更**：`message-service` 模块、Nacos 名与 Java 包已更改为 **`im-service` / `com.weave.im`**。
> 下文提到 `message-service` 处均指现在的 im-service。

> **v2 变更**：上行（客户端 → 服务端）全部改走网关的 HTTP 接口，`ws-service` 只做**下行推送**。
> 相比 v1，删掉了 `/internal/**` 内部接口、`UpstreamClient`、`InternalSecretFilter`，`ws-service` 不再有任何业务依赖。

---

## 1. 设计原则

> **要写业务数据的指令 → HTTP；与连接有状态、低延迟、不落库的指令 → WS。**

| 链路 | 走哪 | 谁处理 |
| --- | --- | --- |
| 下行（推给用户） | `push.exchange` (fanout) → ws-service → 本地连接 | ws-service 只转发，不懂载荷 |
| 上行（发消息、标已读） | 网关 HTTP → message-service | message-service 落库 + 发起推送 |

拆分后的分工：

| 服务 | 职责 | 依赖 |
| --- | --- | --- |
| `ws-service` | Socket.IO 服务端、连接注册表、推送消费、在线态、握手鉴权 | `netty-socketio` + Redis + RabbitMQ（**无 MySQL、无 Feign**） |
| `message-service` | IM、通知、以及所有**写业务数据**的 HTTP 接口 | MySQL + Redis + RabbitMQ |

---

## 2. 搬家清单

### 2.1 迁到 `ws-service`（8 个类）

| 现有文件 | 新位置 |
| --- | --- |
| `push/PushService.java` | `ws/push/PushService.java` |
| `push/PushConsumer.java` | `ws/push/PushConsumer.java` |
| `push/ConnectionRegistry.java` | `ws/connection/ConnectionRegistry.java` |
| `push/ConnectionHandler.java` | `ws/connection/ConnectionHandler.java` |
| `push/OnlineStateService.java` | `ws/online/OnlineStateService.java` |
| `config/SocketIOConfig.java` | `ws/config/SocketIOConfig.java` |
| `config/PushQueueConfig.java` | `ws/config/PushQueueConfig.java`（**必须搬走**，否则 message-service 会绑一条无人消费的匿名队列） |
| `config/TaskConfig.java` | `ws/config/TaskConfig.java` |
| `common/security/SocketAuthenticator.java` | `ws/auth/SocketAuthenticator.java` |
| `test/.../SocketAuthenticatorTest.java` | `ws-service/src/test/...` |

> `push/PushEvent.java` 建议下沉到 `common-spring-boot-starter`：`message-service` 生产推送事件时要用事件名，
> 两处各抄一份迟早会不一致。

### 2.2 留在 `message-service`

- `im/**`、`notification/**` 全部业务代码
- `push/PushGateway.java` —— 业务侧的推送生产入口（`AfterCommit` + `mqUtil.push`）
- `notification/service/NotificationPusher.java`

### 2.3 删除（迁移完成后）

| 文件 | 原因 |
| --- | --- |
| `im/handler/ImSocketHandler.java` | 逻辑搬到 `ImController` / `MessageService` |
| `notification/handler/NotificationSocketHandler.java` | `POST /api/notification/read` 已存在，属重复实现 |
| `push/` 包剩余部分（`PushService`/`PushConsumer`/`ConnectionRegistry`/`ConnectionHandler`/`OnlineStateService`） | 已迁走 |
| `config/SocketIOConfig.java`、`PushQueueConfig.java`、`TaskConfig.java` | 已迁走 |
| `pom.xml` 中的 `netty-socketio` 依赖 | 不再需要 |
| `application.yml` 中的 `socketio:` 段 | 不再需要 |

---

## 3. 新增的 HTTP 接口（message-service）

| 方法 | 路径 | 请求体 | 行为 |
| --- | --- | --- | --- |
| POST | `/api/im/message` | `{toId, content}` | `saveMessage(userId, toId, content)` → `pushGateway.push(toId, MESSAGE_PUSH, PushMessageDto)` → 返回 `Message` |
| POST | `/api/im/read` | `{conversationId, messageId}` | `updateUserLastReadMessageId` + `resetUnreadCount` |
| POST | `/api/notification/read` | `{ids?, type?}` | **已存在，无需新增** |

要点：

1. 用户身份从网关的 `HeaderFilter` 拿（`SecurityUtils.getCurrentUserId()`），**不接受客户端传的 fromId**。
   现有 `SendMessageDTO.fromId` 字段目前被 `client.get(USER_ID)` 覆盖、实际未生效，可以直接删掉：
   留着一个"客户端可以填发送者"的字段，迟早会被人当成可信输入。
2. `@Transactional` + `@CacheEvict` 跟着搬到 HTTP 接口所在的服务方法。
3. 推送放在事务之后（`PushGateway` 内部已有 `AfterCommit`），保证"落库成功才推"。
4. 建议把"落库 + 推送"收成一个服务方法（如 `MessageService.sendAndPush`），controller 保持单行，方便单测。

---

## 4. 前端改动（很小）

| 文件 | 改动 |
| --- | --- |
| `src/api/chatSocket.ts` | `sendMessage()` 实现从 `socket.emit('message:send')` 换成 HTTP 调用，**函数签名不变** |
| `src/components/chat/ChatRoom.vue` | 不用改（仍是 `await sendMessage(...)`） |
| `src/api/chatSocket.ts` | `enterConversation` / `leaveConversation` 目前后端无 handler，属死代码；要么删，要么留作将来"房间广播" |

附带收益：HTTP 响应直接带回服务端保存的 `Message`（id、时间），发送方气泡立即显示确定结果；现在的 socket ack 是空数据。

---

## 5. 配置与端口

| 项 | 值 |
| --- | --- |
| `ws-service` HTTP 端口 | 4310（仅健康检查/actuator） |
| `ws-service` Socket.IO 端口 | **4302（不变）** |
| `message-service` HTTP 端口 | 4300（不变） |

因此：

- `gateway/application-route.yml` 里 `message-websocket` 路由（`uri: http://localhost:4302`）**不用改**
- `weave-frontend/.env` 的 `VITE_SOCKET_URL` **不用改**
- 网关新增业务路由？**不需要**，`/api/im/**`、`/api/notification/**` 已指向 message-service

---

## 6. 安全

- **握手**：`SocketAuthenticator` 原样搬，仍是无状态 JWT 校验；`ws-service` 必须配置同一个 `weave.jwt.secret`（最容易漏的一步，漏了所有握手都会失败）。
- **上行**：回到网关的 `JwtFilter`，与其它接口同一套鉴权；顺带恢复 Sentinel 限流、Bloom 过滤（现在 socket 上行完全绕过网关）。
- **`ws-service` 不需要内部密钥**：它不调任何内部接口，也不写数据库。
- 网关不给 `ws-service` 加任何 `/api/**` 路由。

---

## 7. 迁移步骤

### 方案 A：一次性切换（推荐）

1. 新建 `services/ws-service`：搬 §2.1 的类，改包名，编译通过。
2. `message-service`：新增 `POST /api/im/message`、`POST /api/im/read`，用 curl（带网关签发的 header）验证。
3. 前端：`sendMessage` 改 HTTP，本地验证发消息闭环（此时 socket 仍在 message-service，推送路径未变）。
4. 停 message-service → 起 ws-service（占 4302）→ 起 message-service（不再占 4302）。
5. 验证 §9 全部条目。
6. 删除 §2.3 列出的旧代码与依赖。

> 第 3 步刻意排在拆分之前：**先把上行切到 HTTP（旧 socket 仍在），确认业务闭环；再切换连接层。**
> 这样出问题时能明确区分"是上行改坏了"还是"是连接层拆坏了"。

### 方案 B：灰度（演练"不断连发版"）

推送走 fanout，两个进程可同时在线、各推各的连接，且**不会重复推送**：

1. message-service 的 `socketio.port` 临时改 `4303`。
2. 启动 ws-service（4302），前端 `VITE_SOCKET_URL` 指向 4302。
3. 观察连接数与推送日志，确认无误后下线旧 socket。

---

## 8. 回滚

| 层 | 回滚方式 | 风险 |
| --- | --- | --- |
| 上行改 HTTP | 前端 `sendMessage` 回退 + 接口保留（不冲突） | 极低 |
| 连接层拆分 | revert commit，端口/队列不变 | 低 |
| 数据库 | **无迁移** | 无 |

---

## 9. 验收清单

- [ ] 握手：带 `?token=` 能连；无 token / 过期 token 被拒
- [ ] `POST /api/im/message`：返回完整 `Message`；对端收到 `message:push`
- [ ] 越权：body 里伪造 `toId` 不影响 `fromId`（fromId 必须来自 token）
- [ ] `POST /api/im/read`：未读清零，会话列表正确
- [ ] `POST /api/notification/read`：红点归零，其他端同步
- [ ] 通知 `notification:push` + `notification:unread` 双事件都到
- [ ] 多端登录：两个浏览器都收到推送
- [ ] 断线重连：5 秒内不误判离线；`user:online:{id}` 有值
- [ ] **发版不断连**：只重启 message-service，客户端连接不掉（拆分的核心收益）

---

## 10. 工作量与风险

**工作量**：搬 10 个文件 + 新增 2 个接口 + 前端改 1 个函数 + 删一批旧代码，约半天到一天。

| 风险 | 应对 |
| --- | --- |
| `weave.jwt.secret` 未配置 → 全部握手失败 | 抄 message-service 的 yml；日志会显示"token 中缺少用户ID" |
| 两处都声明匿名队列 → 消息堆积在无人消费的队列 | 立刻删 `message-service` 的 `PushQueueConfig` |
| HTTP 上行丢失"单连接有序"保证 | 前端保持 `await` 串行；将来需要并发时加 `clientSeq` 排序 |
| 多实例 WebSocket 负载均衡需 sticky | 单实例先不管；多实例用 Nginx `ip_hash` 或按 userId 哈希 |
| typing indicator 类高频事件不适合 HTTP | 这类事件保留 WS 通道（目前未实现，不影响） |

---

## 11. 拆分后的收益（可直接写进论文）

1. **职责收敛**：`ws-service` 只做"连接 + 推送"，没有任何业务知识，改动面小。
2. **业务发版不断连**：IM/通知改动不再触发全站重连风暴。
3. **扩容维度独立**：按在线连接数扩容，与业务 QPS 解耦；且它没有数据库连接池，资源占用可预测。
4. **上行回归统一入口**：鉴权、限流、审计、链路追踪都回到网关，不再有"绕过网关的写入口"。
5. **在线态成为全站唯一精确来源**：可再暴露 `GET /internal/online/{userId}`（可选）。
6. **新域接入零改动**：任何服务要推实时消息，只需发一条 `PushTaskDto` 到 `push.exchange`。

---

## 12. 实施记录（已完成）

### 12.1 代码变更

| 类型 | 内容 |
| --- | --- |
| 新增模块 | `services/ws-service`（pom + WsMainApplication + application.yml/dev） |
| 新增（common） | `com.weave.model.constant.PushEvent` —— 事件名契约下沉，两个服务共用 |
| 迁入 ws-service | `auth/SocketAuthenticator`、`config/{SocketIOConfig,PushQueueConfig,TaskConfig}`、`connection/{ConnectionHandler,ConnectionRegistry}`、`push/{PushService,PushConsumer}`、`online/OnlineStateService` |
| 新增接口 | `POST /api/im/message`、`POST /api/im/read`；`ConversationMemberService.markRead`、`MessageService.sendAndPush` |
| 删除 | `im/handler/ImSocketHandler`、`notification/handler/NotificationSocketHandler`、`push/` 其余 6 个类、message-service 的 `netty-socketio` 依赖与 `socketio:` 配置 |
| 前端 | `chatSocket.sendMessage()` 改为 `POST /api/im/message`（签名不变，组件无需改动） |

保留在 message-service 的只有 `push/PushGateway`（推送生产入口，只发 MQ、不持有连接）。

### 12.2 验证

| 项 | 结果 |
| --- | --- |
| `mvn -DskipTests compile`（全 23 个模块） | ✅ BUILD SUCCESS |
| `DomainBoundaryTest`（3）+ `NotificationRendererTest`（6） | ✅ 9 passed |
| `SocketAuthenticatorTest`（7，已迁到 ws-service） | ✅ 7 passed |
| `npm run type-check`（前端） | ✅ 无错误 |
| 运行时联调（需 MySQL/Redis/RabbitMQ/Nacos） | ⬜ 待按 §9 验收 |

### 12.3 本次未覆盖的后续事项

1. **多实例 sticky**：`ws-service` 起两个实例时，网关的 `/socket.io/**` 需要 `ip_hash` 或按 userId 哈希，否则握手与后续帧可能落在不同实例。
2. **前端历史漂移**（与本次拆分无关）：`src/api/chat.ts` 仍在调 `/api/chat/**` 且用 `page/size`，而后端已是 `/api/im/**` + 游标分页，需要单独修。
3. `conversation:enter/leave` 仍无后端 handler，保留为将来"会话房间广播"的入口。
4. 若要暴露精确在线态，可加 `GET /internal/online/{userId}`（本次未做）。
