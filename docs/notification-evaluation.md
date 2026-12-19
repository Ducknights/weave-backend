# chat-service 扩展「通知」功能 · 难度 / 可行性 / 推荐度评估

> **归档说明**：本文评估的是"在 `chat-service` 里加通知"这一时点的可行性。后续已决定同时改名与拆分，落地形态见 [message-service-refactor-plan.md](message-service-refactor-plan.md)：服务名 `chat-service` → `message-service`，包 `com.weave.chat` → `com.weave.message`，库 `weave-chat` → `weave-message`，私信路径 `/api/chat/**` → `/api/im/**`。本文中的文件链接指向的是评估时点的旧路径，仅作历史参考。
>
> 评估结论中仍未落地/被推翻的三条：①"无需改网关路由"已不成立（改为两条新路由）；②"保留 `/api/chat/**` 兼容"已决定**不做**；③手工 ACK 的判断后来修正为——starter 的自定义监听工厂并不吃 `spring.rabbitmq.listener.simple.*`，实际 ACK 模式是 AUTO，只有 `recommend-service` 是手动 ACK。
>
> 另外，本文提到的 "握手鉴权校验 `user:authorities` 缓存是否存在" 也已过时：该缓存已废弃，握手改成和网关一致的无状态 JWT 校验（签名 + 过期），实现见 [SocketAuthenticator](../services/message-service/src/main/java/com/weave/message/common/security/SocketAuthenticator.java)。

> 评估对象：`services/chat-service`（HTTP 4300 + Socket.IO 4302）
> 评估方式：静态代码走查 + 网关路由核对 + MQ 拓扑核对 + 全仓库事件源盘点；**未做运行时启动验证**
> 一句话结论：**通道是现成的，模型也不难，真正的工作量在"事件源接入"和"未读一致性"上；但动手前有三个坑必须先拍板——私信是否进通知、点赞要不要聚合、多端登录要不要支持。这三个问题的答案会直接改写表结构。**

---

## 0. 结论速览

| 问题 | 结论 |
| :--- | :--- |
| 难度 | **中低**。推送通道、在线态、MQ 扇出、游标分页四件基础设施 [chat-service](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java) 全都有，通知是"单用户的单向消息"，比私信简单一档 |
| 可行性 | **高**。无需改网关路由（`/api/chat/**` 已指向 chat-service）、无需新端口、无需新库；空库加一张表即可 |
| 推荐度 | **8 / 10 —— 推荐做，但必须先划清边界**。若把私信也算进通知表，会立刻陷入"双份未读、红点数字对不上"的返工 |
| 工作量 | 后端 **2 人天**（最小闭环：拉取 + 未读 + 审核结果一个源）→ **5–6 人天**（含 Socket 推送、评论/回复、点赞聚合） |
| 最大风险 | ①**点赞通知风暴**（一个热帖 1000 赞 = 1000 行）；②**未读双份**（私信已有一份未读）；③多端登录只推最后一个连接（既有缺陷会被放大） |
| 最大前置 | `chat-service` 声明了 `acknowledge-mode: manual` 但**代码里没有任何 `basicAck`**（[application.yml:38-43](../services/chat-service/src/main/resources/application.yml#L38-L43)）——照抄这个模板做通知消费者，会在 250 条后静默停推。**建议先修再扩** |
| 排序建议 | 先做低频、可验证的链路（审核结果 + 评论回复）跑通模型，再碰点赞聚合；**私信不要进通知表** |

---

## 1. 现状盘点：哪些能直接复用，哪些是坑

### 1.1 可直接复用的资产（这是"中低难度"的依据）

| 资产 | 位置 | 通知能怎么用 | 复用注意 |
| :--- | :--- | :--- | :--- |
| Socket.IO 服务端 + 握手 JWT 鉴权 | [SocketIOConfig.java:53-68](../services/chat-service/src/main/java/com/weave/chat/config/SocketIOConfig.java#L53-L68) | 直接复用同一条长连接，新增 `notification:*` 事件即可，前端不用建第二条连接 | 鉴权校验的是 `user:authorities` 缓存是否**存在**，不是 token 有效期；缓存过期会导致重连失败，通知会一起受影响 |
| 用户 → 连接映射 | [SocketIOEventHandler.java:56](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L56) | `onlineClients` 直接查"在不在线、推给谁" | **一个 userId 只保留最后一个 client**（[:84](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L84) `put` 覆盖），多端登录时通知只会出现在最后登录的端 |
| Redis 在线态 + 30s 续期 | [SocketIOEventHandler.java:85](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L85)、[:113-135](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L113-L135) | 判断"在线推、离线存" | TTL 90s，**不是**真实连接状态；中间有最多 90s 的模糊窗口，别把这当作严格在线判定 |
| MQ 广播式多实例推送 | [SocketIOEventHandler.java:162-175](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L162-L175) | 通知照这个模式：每个实例都消费，命中本地连接才推 | 这条队列**没有 DLQ**（[RabbitMQConfig.java:251-259](../infrastructure/rabbitmq-spring-boot-starter/src/main/java/com/weave/rabbitmq/config/RabbitMQConfig.java#L251-L259)），推失败就丢——通知可以容忍丢推送，因为拉取兜底 |
| 游标分页 + 统一响应体 | [ChatController.java:38-45](../services/chat-service/src/main/java/com/weave/chat/controller/ChatController.java#L38-L45)、`CursorPageDto` | 通知列表直接套同一套 `cursorId + limit` 契约 | 现有实现的 `nextCursorId` 在末页会写出字符串 `"null"`（[:82](../services/chat-service/src/main/java/com/weave/chat/service/impl/MessageServiceImpl.java#L82)），新接口别复制这个写法 |
| 未读/已读游标模式 | [ConversationMemberMapper.java:10-13](../services/chat-service/src/main/java/com/weave/chat/mapper/ConversationMemberMapper.java#L10-L13)、[ConversationMemberServiceImpl.java:35-49](../services/chat-service/src/main/java/com/weave/chat/service/impl/ConversationMemberServiceImpl.java#L35-L49) | "未读计数 + 只前进的已读位置"这套思路可直接迁移 | 但**不要**照抄 `conversation_member` 的一行一计数；通知的量级和维度不一样，见 §4 |

### 1.2 缺口（要新建的东西，比想象中少）

- 没有 notification 表 / 实体 / mapper；
- 没有通知相关的 Controller、VO、ApiStatus；
- 没有统一的"领域事件 → 通知"入口：现在 `AUDIT_*` / `RESULT_*` 两套队列在 [MQueue.java:22-32](../infrastructure/rabbitmq-spring-boot-starter/src/main/java/com/weave/rabbitmq/constant/MQueue.java#L22-L32) 里**声明了但全仓库没有生产者也没有消费者**——这是上一代 draft-service 的遗留，语义上正好可以复用；
- 没有通知推送的 Socket 事件（只有 `message:send` / `message:push` / `message:read` 三个，[:60-64](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L60-L64)）。

### 1.3 三个既有缺陷，通知会把它们放大

| 缺陷 | 证据 | 对通知的影响 | 建议 |
| :--- | :--- | :--- | :--- |
| **声明 manual ack，但从不 ack** | [application.yml:38-43](../services/chat-service/src/main/resources/application.yml#L38-L43) 写 `manual`；全仓库只有 recommend-service 调了 `basicAck`（[UserActionMessageConsumer.java:92](../services/recommend-service/src/main/java/com/weave/recommend/consumer/UserActionMessageConsumer.java#L92)） | 消息长期处于 unacked，Spring 默认 prefetch=250，**累计 250 条后该消费者就收不到新消息**，直到重启重投 | 新消费者显式注入 `Channel` 并 `basicAck`；顺手把 chat 的推送消费者一起修。先用 RabbitMQ 控制台看 `unacked` 是否持续上涨确认 |
| **一个用户只保留一个连接** | [:56](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L56) `Map<Long, SocketIOClient>` | 手机 + 电脑同时在线，通知只到一端；已读状态无法跨端同步 | 若要做多端，改成 `Map<Long, Set<SocketIOClient>>`；不做就明确写进文档"单端优先"，别留下歧义 |
| **事务内发 MQ** | [:140-157](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L140-L157)：`@Transactional` 方法里先 `saveMessage` 再 `mqUtil.pushChatMessage` | 事务回滚时消息已经推给用户了 → 用户点开提示"通知不存在" | 通知必须先落库、**提交后**再推（`TransactionSynchronization#afterCommit`），或走本地消息表 |

---

## 2. 先划边界：「通知」其实是三种东西

这一步比选技术方案重要。三者混在一张表里，未读数一定对不上。

| 维度 | 私信消息 | 互动通知 | 系统通知 |
| :--- | :--- | :--- | :--- |
| 现有载体 | `message` + `conversation_member.unread_count` | 不存在 | 不存在 |
| 语义 | 双向、有会话、可继续对话 | 单向、指向某个业务对象、不可回复 | 单向、运营/公告、全员或分群 |
| 未读口径 | 已有独立未读 | 独立未读 | 通常不计入红点，或单独红点 |
| 是否进通知表 | **建议不进** | 进 | 进（type=SYSTEM） |
| 理由 | 进了就有两份未读、两个红点数字，前端要自己去重；而消息的"未读"语义（读到某条 messageId）和通知的"已读"语义（勾选/清空）不一致 | — | — |

**推荐的边界：**

```
通知中心 = 互动通知（LIKE / COLLECT / COMMENT / REPLY / FOLLOW / MENTION）
         + 系统通知（AUDIT 结果 / CLUB 活动 / SYSTEM 公告）
私信     = 维持现状，不进通知表
前端红点 = notification.unreadCount + conversation.unreadCount（两个独立来源，各自点进去各自清零）
```

如果你希望"一个红点看全部"，那正确做法是加一个**聚合接口**返回两个数，而不是把私信塞进通知表。

---

## 3. 三种落地方案对比

### 方案 A：在 chat-service 内扩展（推荐）

`weave-chat` 加一张 `notification` 表，服务内加 `NotificationController` / `NotificationService` / MQ 消费者，Socket 加 `notification:push`。

- ✅ 长连接、在线态、多实例扇出、游标分页全都不用重写；
- ✅ 前端零改动：`/api/chat/**` 已有路由，Socket 复用同一连接；
- ✅ 与 `conversation_member` 的未读/已读模式同构，评审好讲；
- ❌ 职责变宽：chat-service 从"私信"变成"消息中台"；
- ❌ `weave-chat` 库多一张只增表，需要清理策略。

### 方案 B：新建 notification-service

独立库、独立端口，只存通知，推送仍回落到 chat-service。

- ✅ 微服务边界干净，答辩时"通知中心独立服务"更好讲故事；
- ❌ **它并不解耦推送**：长连接在 chat-service，通知服务要么让前端再建一条 Socket.IO（多端口、多连接，前端负担大），要么把消息再转一手给 chat-service → 多一跳网络、多一个失败点；
- ❌ 多一套 Nacos 注册、数据源、Dockerfile、端口分配、回归测试；
- ❌ 事件源接入的工作量一分没少（这才是大头）。

### 方案 C：纯 Redis 轻量方案

只存"未读计数 + 最近 N 条"（List/ZSet），不落库。

- ✅ 实现最快，一两天能演示；
- ❌ 翻页、按类型筛选、已读状态、历史留存全部做不了；
- ❌ Redis 重启/淘汰即丢通知，答辩演示风险高。

**建议：A 为主。** 如果导师明确要求"独立服务"，用 B，但要在文档里写清"推送通道仍由 chat-service 提供，通知服务只负责存储与事件归集"——这是 B 方案唯一诚实的表述。

| 维度 | A 内扩展 | B 新服务 | C 纯 Redis |
| :--- | :--- | :--- | :--- |
| 新增模块 | 0 | 1 服务 + 1 库 | 0 |
| 增量代码 | ~600–900 行 | ~1200–1600 行 | ~300 行 |
| 前端改动 | 0（复用连接） | 可能新增连接 | 0 |
| 查询能力 | 强 | 强 | 弱 |
| 一致性 | 单库事务 | 跨服务最终一致 | 无持久化 |
| 运维成本 | 低 | 中 | 低 |
| 推荐度 | **8/10** | 5/10 | 3/10 |

---

## 4. 数据模型（按方案 A）

### 4.1 表结构

```sql
CREATE TABLE notification (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL COMMENT '接收者',
    type          VARCHAR(24)  NOT NULL COMMENT 'LIKE/COLLECT/COMMENT/REPLY/FOLLOW/MENTION/AUDIT/CLUB/SYSTEM',
    biz_type      VARCHAR(24)  NOT NULL COMMENT '目标业务类型：POST/COMMENT/USER/CLUB/DRAFT/SYSTEM',
    biz_id        BIGINT       NULL     COMMENT '目标业务ID，SYSTEM 类可空',
    actor_id      BIGINT       NULL     COMMENT '触发者，系统通知为空',
    actor_count   INT          NOT NULL DEFAULT 1 COMMENT '聚合数量（同一目标的多次互动合并）',
    title         VARCHAR(128) NULL,
    content       VARCHAR(512) NULL     COMMENT '已渲染的文案，前端直接展示',
    payload       JSON         NULL     COMMENT '跳转用结构化数据，如 {postId, commentId}',
    is_read       TINYINT      NOT NULL DEFAULT 0,
    read_time     DATETIME     NULL,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dedup (user_id, type, biz_type, biz_id),
    KEY idx_user_read (user_id, is_read, id),
    KEY idx_user_type (user_id, type, id),
    KEY idx_create (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

### 4.2 三个关键决策

**① 单表 + type 区分，不按类型分表。**
理由：列表要"全类型混排 + 单一未读"，分表就得 UNION 再排序，分页会很难写。缺点是 type 多了字段稀疏——接受，因为 `content`/`payload` 本来就是宽松结构。

**② 点赞必须聚合，用 `uk_dedup` 兜住。**
这是**整个功能最大的坑**：一个热门帖被点赞 1000 次，逐条落库就是 1000 行，用户通知列表会被同一条内容刷屏。做法：

```sql
INSERT INTO notification (user_id, type, biz_type, biz_id, actor_id, actor_count, ...)
VALUES (...)
ON DUPLICATE KEY UPDATE
    actor_count = actor_count + 1,
    actor_id = IF(actor_id = VALUES(actor_id), actor_id, VALUES(actor_id)),
    is_read = 0,            -- 重新变为未读
    update_time = NOW();
```

`content` 在 upsert 时按 `actor_count` 重渲染（"张三 等 12 人赞了你的帖子"）。注意：如果 `actor_count > 1` 又想展示"是谁"，就得额外存 `actor_ids` 或单独一张 `notification_actor` 表——**毕设建议只存最新一个 actor + 计数**，够用且简单。

**③ 评论/回复不聚合，走 id 递增。**
评论是"一条一条要看"的，合并了反而丢信息。所以 `uk_dedup` 对 COMMENT/REPLY 其实是天然唯一的（biz_id 是 commentId），不会误合并。

### 4.3 未读数

不要用 `SELECT COUNT(*) WHERE is_read=0` 打在每个页面渲染上。

```
Redis:  notification:unread:{userId}  -> Integer    (StringRedisTemplate.opsForValue().increment)
        通知产生   INCR
        标记已读   DECR / 或直接按 DB 重算回写
        启动/兜底  以 DB 为准校准
```

- `redis-spring-boot-starter` 目前只有 `incrementHash`（[RedisUtil.java:219](../infrastructure/redis-spring-boot-starter/src/main/java/com/weave/redis/util/RedisUtil.java#L219)），没有普通字符串计数器。要么直接用 `StringRedisTemplate`（chat-service 已经注入了），要么给 `RedisUtil` 加一个 `increment`——**改 starter 要记得 `mvn install`**，README 的"常见坑"里专门提过这条。
- 新增缓存区域常量建议放 `CacheKey.NOTIFICATION_UNREAD`，与现有命名风格一致。
- 别学 `conversation` 列表那样加 `@RedisCacheable`（[ConversationServiceImpl.java:95](../services/chat-service/src/main/java/com/weave/chat/service/impl/ConversationServiceImpl.java#L95)）：通知写多读多、还要按类型/已读过滤，缓存失效逻辑会失控，靠索引足够。

---

## 5. 事件源怎么接（真正的工作量在这里）

| 事件 | 现在有没有产出点 | 接入方式 | 增量 |
| :--- | :--- | :--- | :--- |
| **审核通过 / 驳回** | 有，但**不发 MQ**：[DraftServiceImpl.java:157-189](../services/post-service/src/main/java/com/weave/draft/service/impl/DraftServiceImpl.java#L157-L189) 在本地事务里完成 | 注入 `MQUtil`，提交后发一条 `notification` 消息；复用 `RESULT_*` 语义或新加 routing key | **最小**，一个注入 + 一次发送 |
| **点赞 / 收藏** | 有：[PostCommandServiceImpl.java:252-260](../services/post-service/src/main/java/com/weave/post/service/impl/PostCommandServiceImpl.java#L252-L260) → `post.action` 三队列扇出 | 加第 4 条队列 `post_action_queue_4` + binding，chat-service 消费 | 中。**必须扩 DTO**：`PostActionMessageDto` 只有 `userId/postId/action`，缺作者 ID，见下 |
| **评论 / 回复** | **没有**：comment-service 用 MongoDB，全仓库无 MQ 生产者 | comment-service 新增生产者，走 `post.action` 或独立 routing key | 中。同时能顺手修掉一个既有断裂，见下 |
| **关注** | 没有：[RelationServiceImpl.java:178-189](../services/user-service/src/main/java/com/weave/user/service/impl/RelationServiceImpl.java#L178-L189) 只写缓存 | user-service 新增 MQ 生产者 | 中 |
| **社团活动** | 没有 | club-service 新增生产者 | 可选，优先级最低 |
| **系统公告** | 无管理后台（[README.md:43](../README.md#L43) 明确在范围外） | 先不做；需要时直接 SQL 批量插入或留个内部接口 | 跳过 |

### 5.1 点赞/收藏：DTO 缺作者，这一步没法绕过

`PostActionMessageDto` 只有三个字段。通知需要知道"帖子作者是谁"（还要过滤"自己赞自己"）。两条路：

- **A（推荐）生产者侧补字段**：`handlePostAction` 之前 `validatePost(postId)` 已经把 `Post` 查出来了（[:265-270](../services/post-service/src/main/java/com/weave/post/service/impl/PostCommandServiceImpl.java#L265-L270)），只需把它改成返回 `Post`，把 `authorId` 塞进消息。零额外查询。
- **B 消费者侧反查**：chat-service 加 post-service 的 Feign 去查作者。会给 chat-service 引入对 post-service 的依赖，且批量消费时是 N+1。

选 A。注意 `PostActionMessageDto` 在 common starter 里，**改了要 `mvn install`**。

### 5.2 评论：顺手补一条断掉的链路

现在 `post-service` 的 `updateStats` 里有 `COMMENT` / `DELETE_COMMENT` 分支（[:283-284](../services/post-service/src/main/java/com/weave/post/service/impl/PostCommandServiceImpl.java#L283-L284)），但**全仓库没有任何生产者发这两个动作** —— 也就是说评论数从来没被更新过（comment-service 不产生 MQ，也没有调 post-service 的 HTTP）。

做通知时在 comment-service 的 `addComment`（[CommentServiceImpl.java:99-104](../services/comment-service/src/main/java/com/weave/comment/service/impl/CommentServiceImpl.java#L99-L104) 处有 `parentId`，正好能区分"评论"和"回复"）发一条消息，**一条消息同时喂"帖子评论计数"和"通知"两个消费者**，是最省事的顺带收益。

注意：comment-service 是 MongoDB，与 MySQL 不同源，**不能同事务**，只能接受"评论成功但通知丢了"的最终一致。这对通知可以接受。

---

## 6. 接口契约

### 6.1 REST

```
GET  /api/chat/notifications?type=&cursorId=&limit=    → CursorPageDto<NotificationVo, String>
GET  /api/chat/notifications/unread-count              → { total, byType: {LIKE:3, COMMENT:1, ...} }
POST /api/chat/notifications/read                      → body: { ids: [...] } 或 { type: "LIKE" } 全部
POST /api/chat/notifications/read-all
```

- 路由不用改：`/api/chat/**` 已经指向 chat-service（[application-route.yml:10-15](../gateway/src/main/resources/application-route.yml#L10-L15)）；
- 需要登录，**不用动白名单**；
- 复用 `CursorPageDto`（[ChatController.java:38-45](../services/chat-service/src/main/java/com/weave/chat/controller/ChatController.java#L38-L45) 的写法），按 `id DESC` 游标翻页，不用 offset；
- `NotificationVo` 里 `id` / `bizId` 用 `@JsonSerialize(using = ToStringSerializer.class)`，和 `CursorPageDto` 一致——**前端雪花/长整型精度问题**在这个项目里已经是既有约定。

### 6.2 Socket.IO 事件

| 事件 | 方向 | 载荷 | 说明 |
| :--- | :--- | :--- | :--- |
| `notification:push` | 服务端 → 客户端 | `NotificationVo`（单条） | 与 `message:push` 并列，前端按 event 名分发 |
| `notification:unread` | 服务端 → 客户端 | `{ total, byType }` | 增量推送，省一次 HTTP |
| `notification:read` | 客户端 → 服务端 | `{ ids }` / `{ type }` | 可选；不做就只能靠 HTTP，多端已读不同步 |

命名严格跟现有风格（`message:send` / `message:push` / `message:read`），别混用 camelCase。

---

## 7. 一致性与可靠性

```
                    ┌──────────────┐
事件源               │  MQ 广播      │
post / comment ───► │ notification │ ───► 所有 chat-service 实例
user / draft        │   _queue     │       ├─ 本地有连接 → notification:push
                    └──────────────┘       └─ 无连接     → 什么都不做（拉取兜底）
                            │
                            ▼
                    先写 DB（事务内）+ 更新 Redis 未读
                    提交后 才发 MQ
```

四条硬要求：

1. **顺序**：先落库、事务提交、再发 MQ。用 `TransactionSynchronizationManager.registerSynchronization(...afterCommit...)`，不要学现私信那种"事务方法里直接 `mqUtil.push`"。
2. **幂等**：MQ 是 at-least-once，且当前 ack 有问题（§1.3）会重投。靠 `uk_dedup` + upsert 天然幂等；系统通知（无 biz_id）需要一个 `dedup_id` 字段或允许重复。
3. **多实例**：必须走 MQ 广播，**不能**直接调本实例的 `onlineClients`（用户可能连在别的实例上）。现有 `chat.push` 已经是对的，照抄。
4. **离线**：不做离线推送、不入离线队列。用户下次拉列表即可——这和私信的策略一致（仓库里注释写的"等待客服端主动拉取"其实是"客户端"，[:169](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L169)，顺手改个错别字）。

---

## 8. 性能与容量

| 关注点 | 建议 |
| :--- | :--- |
| 分页 | `WHERE user_id=? AND id < ? ORDER BY id DESC LIMIT ?`，走 `idx_user_read`；**禁止 offset** |
| 未读数 | Redis 计数器；DB 真源；提供一次"已读全部"时的重算兜底 |
| 表增长 | 只增表。建议按 `create_time` 保留 **90 天**，定时任务 `DELETE ... LIMIT 1000` 分批删（别一条大 DELETE 锁表）；参考 `TaskConfig` 已有的 `ThreadPoolTaskScheduler`（[TaskConfig.java:12-22](../services/chat-service/src/main/java/com/weave/chat/config/TaskConfig.java#L12-L22)） |
| 热 key | 聚合后单用户行数可控；`SYSTEM` 全员公告如果是"每人一行"，10 万用户 = 10 万行 —— 毕设规模可以接受，真要优化就改成"公告表 + 用户已读位图" |
| 大 V 场景 | 聚合是关键。没有聚合时，一个 1 万赞的帖子会直接把某用户的通知表打爆 |

---

## 9. 工作量拆解（人天）

| 阶段 | 内容 | 人天 |
| :--- | :--- | :--- |
| 前置 | 修 manual ack（chat 推送消费者）、验证 unacked | 0.5 |
| M1 最小闭环 | 建表 + 实体 + mapper + `NotificationService` + 3 个 REST + 审核结果接入 | 1.5 |
| M2 实时 | `notification:push` / `notification:unread` + MQ 队列与消费者（多实例） | 0.5 |
| M3 互动 | 评论/回复接入（comment-service 生产者 + 计数顺带修复） | 1.0 |
| M4 聚合 | 点赞/收藏接入 + `uk_dedup` upsert + 文案重渲染 + 自赞过滤 | 1.0 |
| M5 收尾 | 清理定时任务、类型常量、单元测试、README/API 文档 | 0.5–1.0 |
| 可选 | 多端连接重构（`Map<Long, Set<Client>>`） | 0.5–1.0 |
| 可选 | 前端通知页 + 红点（不在本仓库范围） | 2–3（前端） |

**结论**：只做 M1 是 **2 人天**（能演示"审核结果通知 + 列表 + 未读"）；做完 M1–M4 是 **5–6 人天**。

---

## 10. 风险清单

| 级别 | 风险 | 触发条件 | 缓解 |
| :--- | :--- | :--- | :--- |
| 🔴 高 | **未读双份**，红点数字对不上 | 私信也写进 notification 表 | 私信不进通知表（§2）；红点 = 两个独立来源 |
| 🔴 高 | **点赞通知风暴** | 没做聚合就上线 | `uk_dedup` + `actor_count` 合并 |
| 🟠 中 | 通知推了但查不到 | 事务内发 MQ，事务回滚 | `afterCommit` 再发 |
| 🟠 中 | 消费者 250 条后静默停推 | `manual` + 从不 ack + 默认 prefetch | 显式 `basicAck`（且这是全仓库 5 个服务的共性问题） |
| 🟠 中 | 多端登录只推一端 | `Map<Long, Client>` 单值 | 明确"单端优先"或重构为 Set |
| 🟠 中 | 关注/评论源需要各服务新增生产者 | 改了 common DTO / starter | 改完 `mvn -DskipTests install`，否则服务仍用 `.m2` 旧 jar |
| 🟡 低 | comment-service 与 MySQL 不同源，无法同事务 | 评论成功但通知丢 | 接受最终一致；提供补偿任务或日志告警 |
| 🟡 低 | 网关里 `chat-service` 路由定义了两次（[:10](../gateway/src/main/resources/application-route.yml#L10)、[:64](../gateway/src/main/resources/application-route.yml#L64)） | 既存问题 | 顺手删一条 |
| 🟡 低 | 只增表无限增长 | 无清理 | 90 天分批删 |

---

## 11. 建议的实施顺序

```
M0  修 ack（0.5d）—— 不改这个，M2 之后会间歇性"通知不推"
M1  notification 表 + 拉取 + 未读 + 审核结果（1.5d）—— 端到端可演示，风险最低
M2  Socket 推送 + MQ 多实例（0.5d）—— 复用 message:push 模式
M3  评论/回复接入（1d）—— 顺带修复帖子评论计数
M4  点赞/收藏 + 聚合（1d）—— 必须做，否则不能上线
M5  清理任务 + 测试 + 文档（0.5–1d）
```

**不要一开始就做**：多端已读同步、通知偏好/免打扰、邮件或 App 推送、系统公告后台。这四项每一项都能单独吃掉 1–2 天，且对"通知功能可用"没有决定性影响。

---

## 12. 需要你拍板的四个点

| # | 问题 | 我的默认建议 |
| :--- | :--- | :--- |
| 1 | 通知要覆盖哪些类型？私信算不算？ | 私信**不算**；覆盖 审核结果 / 评论回复 / 点赞收藏 / 关注 |
| 2 | 要不要支持多端同时在线并各自收到通知？ | **暂时不做**，文档写明"单端优先"，省 0.5–1 天 |
| 3 | 点赞要不要做聚合？ | **必须做**，否则表会被打爆 |
| 4 | 放 chat-service 还是新建服务？ | 放 **chat-service**；若导师要求独立服务，按方案 B，但推送仍回落 chat-service |

---

## 附：涉及改动的文件清单（预估）

| 模块 | 改动 |
| :--- | :--- |
| `services/chat-service` | 新增 `model/entity/Notification`、`model/vo/NotificationVo`、`model/enums/NotificationType`、`mapper/NotificationMapper`、`service/NotificationService(+Impl)`、`controller/NotificationController`、`consumer/NotificationPushConsumer`；改 `SocketIOEventHandler`（新增事件常量 + 推送方法 + `basicAck`） |
| `infrastructure/common-spring-boot-starter` | `PostActionMessageDto` 加 `authorId`（可选）；新增 `NotificationMessageDto` |
| `infrastructure/rabbitmq-spring-boot-starter` | `MQueue` 加 routing key/queue 常量；`RabbitMQConfig` 加 binding（+DLQ）；`MQUtil` 加 `sendNotification` |
| `infrastructure/redis-spring-boot-starter` | `CacheKey` 加 `NOTIFICATION_UNREAD`；`RedisUtil` 加普通计数器（可选） |
| `services/post-service` | `DraftServiceImpl` 注入 `MQUtil` 发审核结果；`PostCommandServiceImpl` 传 `authorId` |
| `services/comment-service` | 新增 MQ 生产者（评论/回复） |
| `services/user-service` | 新增 MQ 生产者（关注） |
| `docs` | 本评估 + 一份 `notification-api.md`（如需要） |