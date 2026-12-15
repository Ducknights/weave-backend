# chat-service → message-service：服务改名 + 私信 / 通知双域拆分方案

> 前置阅读：[通知功能评估](notification-evaluation.md)
> 方案形态：**一个服务、两个域**（私信 `im` + 通知 `notification`），靠包、表、接口、MQ、Socket 事件五条线做物理隔离，保留未来拆成两个工程的缝
> 一句话结论：**把 `chat` 这个名字换成 `message`（伞名），下面分成 `im` 和 `notification` 两个互不 import 的子域；推送能力抽成共享层 `push`。改动集中在 30 个文件的重排 + 1 张新表 + 网关 3 条路由，纯改名阶段不碰任何业务逻辑。**

> **实施状态：已按本方案落地（分支 `feature/message-service`），但有一处与正文不同——不保留兼容接口。**
> `/api/chat/**` 与 `lb://chat-service` 路由已直接删除，新契约为 `/api/im/**` + `/api/notification/**`，前端需同步切换。
> 因此文中 §8 关于 `RewritePath` 兼容路由的描述属于"若要兼容"的备选，**不是**当前代码形态；`services/chat-service` 目录已不存在。
> 落地后的自检：`mvn -pl services/message-service test -Dtest=NotificationRendererTest,DomainBoundaryTest`（纯单测，不需要中间件）。

---

## 0. 结论速览

| 项 | 方案 |
| :--- | :--- |
| 新服务名 | **`message-service`（消息中心：私信 + 通知）** |
| 新包名 | `com.weave.message`，下分 `im` / `notification` / `push` / `common` |
| 端口 | **不变**：HTTP 4300、Socket.IO 4302 |
| 数据库 | `weave-chat` → **`weave-message`** |
| 表 | 私信：`im_conversation` / `im_conversation_member` / `im_message`；通知：`notification` |
| HTTP 路径 | 私信 `/api/im/**`、通知 `/api/notification/**`（**不保留兼容路由**，`/api/chat/**` 直接删除） |
| Socket 事件 | 私信沿用 `message:*`，通知新增 `notification:*`（同一条连接，靠 event 名分流） |
| 部署单元 | **1 个**（不是 2 个），原因见 §2 |
| 改名阶段工作量 | **1 人天**（纯结构，零逻辑改动） |
| 含通知功能总工作量 | **5.5–6 人天**（拆分见 §9） |
| 最大风险 | 前端契约断裂、MQ 孤儿队列残留、WebSocket 路由硬编码（§10） |

---

## 1. 命名决策

### 1.1 候选对比

| 候选 | 中文 | 能覆盖通知吗 | 评价 |
| :--- | :--- | :--- | :--- |
| **`message-service`** | 消息服务 / 消息中心 | ✅ "消息"在中文里天然包含通知 | **推荐**。站内消息中心 = 私信 + 通知，伞名成立；与已有的 `message` 表、`message:*` 事件名一致，改名成本最低 |
| `im-service` | 即时通讯服务 | ❌ | 名字只覆盖私信，装了通知就名不副实；除非拆成两个服务才合理 |
| `notification-service` | 通知服务 | ❌ 反向不覆盖私信 | 同上 |
| `msg-center` | 消息中心 | ✅ | 语义好，但不符合仓库 `*-service` 的命名惯例 |
| `comm-service` | 通讯服务 | 勉强 | 太泛，且和 `comment-service` 容易混 |
| `inbox-service` | 收件箱服务 | ✅ | 语义其实很准（私信和通知都是"收件箱条目"），但国内项目不常用，答辩要多解释一句 |

**拍板：`message-service`。**

> 有一个术语层叠要注意：**服务名**的 `message` 是伞名（消息中心），**私信域**的事件名 `message:*` 是窄义（聊天消息）。为了避免混淆，代码里私信域的包名统一用 `im`，事件名保持 `message:*` 不动（前端零改动）。

### 1.2 目录 / 构件命名

```
services/message-service/                 ← 原 services/chat-service/
├── pom.xml                               artifactId: message-service
└── src/main/java/com/weave/message/      ← 原 com.weave.chat/
```

需要同步改的三处：

| 文件 | 改动 |
| :--- | :--- |
| [services/pom.xml:19](../services/pom.xml#L19) | `<module>chat-service</module>` → `<module>message-service</module>` |
| [services/chat-service/pom.xml:12](../services/chat-service/pom.xml#L12) | `<artifactId>` 改名 |
| 根 `pom.xml` | **不用改**（只列 `gateway` / `infrastructure` / `services` 三个聚合模块） |

---

## 2. 拆分形态：一个服务两个域，还是两个服务？

### 方案 A（推荐）：一个服务，两个互不 import 的子域

```
message-service（4300 / 4302）
├── im/            私信域
├── notification/  通知域
├── push/          共享推送层（两域唯一的横向依赖）
└── common/        异常、通用常量、Feign
```

- ✅ **长连接只有一条**。Socket.IO 是"一个端口一个连接"，前端不需要为通知再建一条 WS；
- ✅ 推送、在线态、心跳续期只实现一次；
- ✅ 两域在包/表/接口/队列/事件五个维度完全隔离，ArchUnit 一条规则就能守住边界；
- ✅ 未来要拆时，`notification` 只需要依赖 `push` 的门面，替换成内部 HTTP 即可；
- ❌ 单进程，通知的流量和私信共享线程池 / 连接数。

### 方案 B：两个独立工程（`im-service` + `notification-service`）

- ✅ 微服务边界最干净，答辩时"独立通知服务"的故事好讲；
- ❌ **通知的推送仍然要回到 `im-service`**——长连接在它那里。于是 `notification-service` 必须依赖 `im-service`（内部 HTTP 或再加一条 MQ），多一跳网络、多一个失败点；
- ❌ 或者让 `notification-service` 自己起一个 Socket.IO（4303），前端维持两条长连接——毕设前端的负担；
- ❌ 多一套 Nacos 注册、数据源、端口、Dockerfile、回归测试；
- ❌ 事件源接入的工作量**一分没少**（那才是大头）。

### 结论

**先做 A。** B 的收益（解耦）在"只有一个前端、一个连接"的前提下不成立；而 A 已经把拆分的缝留好了：

| 拆分触发条件 | 说明 |
| :--- | :--- |
| 通知的写入量 / 存储量需要独立扩缩容 | 私信是低频双向，通知是高频扇出，量级差一个数量级 |
| 通知需要独立发布节奏 | 加一种通知类型不应该重启私信服务 |
| 团队 > 2 人，需要并行开发 | 包级边界已经够用，工程级边界是额外收益 |

真到那天，`notification/` 整包搬走 + 改一处 `PushService` 实现为一个 HTTP 客户端即可——**前提是现在就定死"两域不许互相 import"**。

---

## 3. 目标包结构

```text
com.weave.message
├── MessageMainApplication.java
├── config/
│   ├── SocketIOConfig.java              # 握手鉴权、Jackson、端口（原样搬）
│   └── TaskConfig.java                  # 线程池（原样搬）
├── push/                                # ★ 共享推送层：两域唯一的横向依赖
│   ├── ConnectionRegistry.java          #    userId -> Set<SocketIOClient>
│   ├── ConnectionHandler.java           #    @OnConnect / @OnDisconnect / 心跳续期
│   ├── OnlineStateService.java          #    Redis USER_ONLINE（90s TTL）
│   ├── PushService.java                 #    push(userId, event, payload)
│   └── constant/PushEvent.java          #    事件名常量
├── common/
│   ├── exception/BusinessException.java
│   ├── constant/CommonCacheTTL.java
│   └── feign/UserInfoFeign.java         # 两域都可能要渲染昵称/头像
│       └── fallback/UserInfoFeignFallbackFactory.java
├── im/                                  # ★ 私信域（原 chat 的全部逻辑）
│   ├── controller/ImController.java
│   ├── handler/ImSocketHandler.java     #    message:send / message:read
│   ├── consumer/ImPushConsumer.java     #    im.push 广播消费
│   ├── service/
│   │   ├── MessageService.java  (+impl)
│   │   ├── ConversationService.java (+impl)
│   │   └── ConversationMemberService.java (+impl)
│   ├── mapper/
│   │   ├── MessageMapper.java
│   │   ├── ConversationMapper.java
│   │   └── ConversationMemberMapper.java
│   └── model/
│       ├── entity/(Message, Conversation, ConversationMember)
│       ├── dto/(SendMessageDTO, MessageReadDTO, ConversationMemberParam, PushMessageDto)
│       ├── vo/ConversationVo.java
│       ├── enums/(ImApiStatus, MessageType)
│       └── constant/CacheTTL.java
└── notification/                        # ★ 通知域（新增）
    ├── controller/NotificationController.java
    ├── handler/NotificationSocketHandler.java   # notification:read（可选）
    ├── consumer/NotificationCreateConsumer.java # 唯一落库入口
    ├── service/NotificationService.java (+impl)
    ├── mapper/NotificationMapper.java
    └── model/
        ├── entity/Notification.java
        ├── dto/NotificationMessageDto.java      # MQ 载荷
        ├── vo/NotificationVo.java
        └── enums/(NotificationType, NotificationApiStatus)
```

### 3.1 依赖方向（唯一合法形状）

```mermaid
flowchart TB
    subgraph IM["im 私信域"]
        IMC["ImController / ImSocketHandler / ImPushConsumer"]
    end
    subgraph NOTI["notification 通知域"]
        NC["NotificationController / NotificationCreateConsumer"]
    end
    subgraph PUSH["push 共享层"]
        PS["PushService"]
        REG["ConnectionRegistry"]
    end
    subgraph COMMON["common"]
        FEIGN["UserInfoFeign"]
        EX["BusinessException"]
    end

    IMC --> PS
    NC --> PS
    IMC --> REG
    NC --> REG
    PS --> REG
    IMC --> FEIGN
    NC --> FEIGN
```

**五条边界规则（建议用 ArchUnit 断言，答辩也是一个亮点）：**

1. `im.*` **不得** import `notification.*`，反之亦然；
2. 两域只能通过 `push.*` 和 `common.*` 共用代码；
3. `push.*` 不得 import 任何业务域；
4. 两域**不共享表、不共享 Redis key、不共享 MQ 队列**；
5. 跨域通信一律走 MQ，不允许进程内直接调用对方 Service。

```java
// 建议加一个 ArchUnit 测试，把规则变成 CI 约束
@AnalyzeClasses(packages = "com.weave.message")
class DomainBoundaryTest {
    @ArchTest
    static final ArchRule im_must_not_depend_on_notification =
        noClasses().that().resideInAPackage("..im..")
            .should().dependOnClassesThat().resideInAPackage("..notification..");
    // 反向 + push 不依赖业务域 同理
}
```

---

## 4. 文件级重构映射（旧 → 新）

| 现在 | 迁移后 | 说明 |
| :--- | :--- | :--- |
| `chat/ChatMainApplication` | `message/MessageMainApplication` | 包名 + 类名 |
| `chat/config/SocketIOConfig` | `message/config/SocketIOConfig` | 内容不变，只改包 |
| `chat/config/TaskConfig` | `message/config/TaskConfig` | 同上 |
| `chat/controller/ChatController` | `message/im/controller/ImController` | 路径改 `/api/im` |
| `chat/service/SocketIOEventHandler` | **拆成 4 个类**（见 §4.1） | 本次唯一有"设计"成分的改动 |
| `chat/service/MessageService(+Impl)` | `message/im/service/…` | 原样 |
| `chat/service/ConversationService(+Impl)` | `message/im/service/…` | 原样 |
| `chat/service/ConversationMemberService(+Impl)` | `message/im/service/…` | 原样 |
| `chat/mapper/*Mapper`（3 个） | `message/im/mapper/…` | `@TableName` 加 `im_` 前缀 |
| `chat/model/entity/*`（3 个） | `message/im/model/entity/…` | 同上 |
| `chat/model/dto/*`（4 个） | `message/im/model/dto/…` | 原样 |
| `chat/model/vo/ConversationVo` | `message/im/model/vo/…` | 原样 |
| `chat/model/enums/ChatApiStatus` | `message/im/model/enums/ImApiStatus` | 类名一起改 |
| `chat/model/enums/MessageType` | `message/im/model/enums/MessageType` | 原样 |
| `chat/model/constant/CacheTTL` | `message/im/model/constant/CacheTTL` | 原样 |
| `chat/exception/BusinessException` | `message/common/exception/…` | 两域共用 |
| `chat/feign/UserInfoFeign(+fallback)` | `message/common/feign/…` | 两域都可能用 |
| `resources/application*.yml` | 同目录 | `spring.application.name` + 库名 |
| `test/ChatServerTest` | `test/MessageServerTest` | 类名 |
| — | `message/notification/**` | **新增** |
| — | `message/push/**` | **新增** |

### 4.1 `SocketIOEventHandler` 的拆分（关键一步）

现在这 208 行同时干四件事：连接生命周期、在线态续期、私信收发、消息广播。不拆就无法让通知域复用推送而不同时 import 私信类。

| 职责 | 现在的位置 | 拆到 | 说明 |
| :--- | :--- | :--- | :--- |
| `@OnConnect` / `@OnDisconnect` / 在线 TTL 续期 | [L80-135](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L80-L135) | `push/ConnectionHandler` + `push/OnlineStateService` | 两域共享 |
| `onlineClients` 映射 | [:56](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L56) | `push/ConnectionRegistry` | **顺手改成 `Map<Long, Set<SocketIOClient>>`**，支持多端 |
| `message:send` / `message:read` 业务 | [L140-157](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L140-L157)、[L180-199](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L180-L199) | `im/handler/ImSocketHandler` | 私信域 |
| `chat.push` 消费 + 推送 | [L162-175](../services/chat-service/src/main/java/com/weave/chat/service/SocketIOEventHandler.java#L162-L175) | `im/consumer/ImPushConsumer` + `push/PushService` | 推送逻辑下沉到 PushService |

拆分后 `PushService` 就是通知域唯一需要认识的东西：

```java
public interface PushService {
    /** 推给本实例上该用户的所有连接；不在线则静默返回 */
    void push(Long userId, String event, Object payload);
    /** 只更新红点，不推列表 */
    void pushUnread(Long userId, UnreadVo unread);
    boolean isOnline(Long userId);
}
```

> `isOnline` 读的是 Redis 的 90s TTL，**不是**真实连接状态，注释里写清楚，别让通知域误用成"必须在线"。

---

## 5. 数据层：库名、表名、迁移

### 5.1 命名

| 现在 | 迁移后 |
| :--- | :--- |
| 库 `weave-chat` | 库 `weave-message` |
| `conversation` | `im_conversation` |
| `conversation_member` | `im_conversation_member` |
| `message` | `im_message` |
| — | `notification`（新增） |

加 `im_` 前缀的理由：在同一个库里，"私信三张表 + 通知一张表"一眼能分开，和包结构对得上。**代价**是 `@TableName` 三处 + `MessageMapper` 的原生 SQL 一处要改（[MessageMapper.java:13-18](../services/chat-service/src/main/java/com/weave/chat/mapper/MessageMapper.java#L13-L18) 里硬编码了表名 `message`）。

> 如果不想动表名，只改库名也成立——但那样"两部分"只在代码层可见，数据库层看不清。建议改。

### 5.2 迁移脚本

```sql
-- 1. 建新库（字符集与旧库保持一致）
CREATE DATABASE IF NOT EXISTS `weave-message`
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- 2. 原子重命名（MySQL 支持跨库 RENAME，瞬间完成，不复制数据）
RENAME TABLE
  `weave-chat`.`conversation`        TO `weave-message`.`im_conversation`,
  `weave-chat`.`conversation_member` TO `weave-message`.`im_conversation_member`,
  `weave-chat`.`message`             TO `weave-message`.`im_message`;

-- 3. 通知表（详见 notification-evaluation.md §4.1）
CREATE TABLE `weave-message`.`notification` (
  id          BIGINT      NOT NULL AUTO_INCREMENT,
  user_id     BIGINT      NOT NULL COMMENT '接收者',
  type        VARCHAR(24) NOT NULL COMMENT 'LIKE/COLLECT/COMMENT/REPLY/FOLLOW/MENTION/AUDIT/CLUB/SYSTEM',
  biz_type    VARCHAR(24) NOT NULL COMMENT 'POST/COMMENT/USER/CLUB/DRAFT/SYSTEM',
  biz_id      BIGINT      NULL,
  actor_id    BIGINT      NULL,
  actor_count INT         NOT NULL DEFAULT 1,
  title       VARCHAR(128) NULL,
  content     VARCHAR(512) NULL,
  payload     JSON         NULL,
  is_read     TINYINT     NOT NULL DEFAULT 0,
  read_time   DATETIME    NULL,
  create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_dedup (user_id, type, biz_type, biz_id),
  KEY idx_user_read (user_id, is_read, id),
  KEY idx_user_type (user_id, type, id),
  KEY idx_create (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 确认无误后再删旧库（不要和第 2 步放在同一次执行里）
-- DROP DATABASE `weave-chat`;
```

同时改 [application-dev.yml](../services/chat-service/src/main/resources/application-dev.yml) 的 `jdbc:mysql://localhost:3306/weave-chat` → `weave-message`。

### 5.3 私信表保持"就绪"，通知表独立

两域不共享表，也就**不允许**在通知查询里 join `im_*` 表。通知的 `content` 在写入时就把文案渲染好（存快照），跳转靠 `payload` 里的 ID，前端自己按 `bizType` 去调对应接口。这是"两部分"能真正分开的前提。

---

## 6. 接口层：路径与网关

### 6.1 REST 路径划分

| 域 | 路径 | 状态 |
| :--- | :--- | :--- |
| 私信 | `GET /api/im/conversations` | 由 `/api/chat/conversations` 迁移 |
| 私信 | `GET /api/im/conversation/{id}/messages` | 由 `/api/chat/...` 迁移 |
| 私信 | `GET /api/im/health` | 迁移 |
| 通知 | `GET /api/notification/list?type=&cursorId=&limit=` | 新增 |
| 通知 | `GET /api/notification/unread-count` | 新增 |
| 通知 | `POST /api/notification/read` | 新增 |
| 通知 | `POST /api/notification/read-all` | 新增 |

### 6.2 网关路由（[application-route.yml](../gateway/src/main/resources/application-route.yml)）

```yaml
        # 私信域
        - id: message-service-im
          uri: lb://message-service
          predicates:
            - Path=/api/im/**

        # 通知域
        - id: message-service-notification
          uri: lb://message-service
          predicates:
            - Path=/api/notification/**

        # 兼容旧路径（保留一个迭代，前端切完就删）
        - id: message-service-im-legacy
          uri: lb://message-service
          predicates:
            - Path=/api/chat/**
          filters:
            - RewritePath=/api/chat/(?<segment>.*), /api/im/$\{segment}

        # WebSocket（沿用）
        - id: message-websocket
          uri: http://localhost:4302
          predicates:
            - Path=/socket.io/**
```

顺手清掉现有的**重复路由**：`chat-service` 在 [L10](../gateway/src/main/resources/application-route.yml#L10) 和 [L64](../gateway/src/main/resources/application-route.yml#L64) 各定义了一次，迁移后只留一套。

> `RewritePath` 是 Spring Cloud Gateway 的 YAML 写法，注意 `${segment}` 里的 `$` 在 YAML 中要转义成 `$\{segment}`，否则会被当作属性占位符解析。

### 6.3 白名单

[application-whitelist.yml:21-23](../gateway/src/main/resources/application-whitelist.yml#L21-L23) 只放行了 `/socket.io/**`，**不需要改**。通知接口需要登录，恰好应该被拦。

---

## 7. Socket.IO 事件划分

同一条连接，靠 event 名前缀分流：

| 域 | 方向 | 事件 | 载荷 |
| :--- | :--- | :--- | :--- |
| 私信 | C → S | `message:send` | `SendMessageDTO`（不变） |
| 私信 | S → C | `message:push` | `Message`（不变） |
| 私信 | C → S | `message:read` | `MessageReadDTO`（不变） |
| 通知 | S → C | `notification:push` | `NotificationVo` |
| 通知 | S → C | `notification:unread` | `{ total, byType }` |
| 通知 | C → S | `notification:read` | `{ ids }` / `{ type }`（可选，不做就走 HTTP） |

**私信三个事件名不动**，前端代码零改动——这是刻意保留的，别为了"看起来统一"改成 `im:*`，那是纯粹的成本。

---

## 8. MQ 拓扑划分

### 8.1 现有拓扑有个真问题，迁移时一并修

`chat.push` 现在只声明了**一条** `chat_push_queue`（[RabbitMQConfig.java:251-259](../infrastructure/rabbitmq-spring-boot-starter/src/main/java/com/weave/rabbitmq/config/RabbitMQConfig.java#L251-L259)）。多实例同时消费**同一条**队列 = 竞争消费，每条消息只会被**一个**实例拿到；如果那个实例上恰好没有该用户的连接，推送就丢了。

README 里写的"多实例推送"（[README.md:137](../README.md#L137)）在当前拓扑下**并不成立**——它只在"用户连着的那个实例刚好抢到消息"时生效。

正确做法是**广播**：`fanout` 交换机 + 每个实例声明一个匿名、自动删除的队列。

### 8.2 目标拓扑

```mermaid
flowchart LR
    POST["post-service<br/>点赞/收藏/审核"] -->|notification.create| TX[("notification.exchange<br/>topic")]
    CMT["comment-service<br/>评论/回复"] -->|notification.create| TX
    USR["user-service<br/>关注"] -->|notification.create| TX

    TX --> QC["notification_create_queue<br/>单点消费 · 带 DLQ"]
    QC --> CONS["NotificationCreateConsumer<br/>落库 + 聚合 + 更新未读"]
    CONS -->|afterCommit| FX[("notification.push.exchange<br/>fanout")]
    FX -->|每实例匿名队列| P1["实例 A 本地推送"]
    FX -->|每实例匿名队列| P2["实例 B 本地推送"]

    WS["message:send"] --> SAVE["私信落库"]
    SAVE -->|afterCommit| IX[("im.push.exchange<br/>fanout")]
    IX -->|每实例匿名队列| P1
    IX -->|每实例匿名队列| P2
```

**两条关键区别：**

| 环节 | 交换机类型 | 消费方式 | 为什么 |
| :--- | :--- | :--- | :--- |
| `notification.create` | topic | 单点（一条持久队列，多实例竞争） | 通知**只能落库一次**，否则重复通知 |
| `notification.push` / `im.push` | **fanout** | 广播（每实例匿名队列） | 用户可能连在任一实例，**每个实例都要看到** |

Spring AMQP 里匿名队列用 `new AnonymousQueue()`，实例下线自动删除，不用手工清理。

### 8.3 MQ 常量改动（[MQueue.java](../infrastructure/rabbitmq-spring-boot-starter/src/main/java/com/weave/rabbitmq/constant/MQueue.java)）

| 现在 | 迁移后 |
| :--- | :--- |
| `CHAT_PUSH_ROUTING_KEY = "chat.push"` | 删除 |
| `CHAT_PUSH_QUEUE = "chat_push_queue"` | 删除（改匿名队列） |
| — | `PUSH_EXCHANGE = "push.exchange"`（fanout，**私信与通知共用**） |
| — | `NOTIFICATION_EXCHANGE = "notification.exchange"` |
| — | `NOTIFICATION_CREATE_QUEUE = "notification_create_queue"` + DLQ |

> **实施时的修正**：正文原本打算给私信和通知各一个推送交换机（`im.push.exchange` / `notification.push.exchange`），实际落地时合并成了一个 `push.exchange`。理由是推送是唯一必须共享的那条线——一个 Socket.IO、一条长连接、一个 `PushService`，分开只会得到两套一样的交换机/队列/消费者；域之间的差异全部由消息里的 `event` 字段表达。
>
> `MQUtil` 最终是 `push(PushTaskDto)` + `sendNotification(NotificationMessageDto)`，`pushChatMessage` 已删除。

> **孤儿队列**：改完之后 `chat_push_queue` 会留在 broker 上（声明过就存在）。发布步骤里必须有一步：确认队列为空 → 删除。否则以后排障时会被这个"没人消费的队列"误导。

---

## 9. Redis 与缓存划分

| 用途 | Key | 域 | 变化 |
| :--- | :--- | :--- | :--- |
| 在线态 | `user:online:{id}` | 共享 | 不变（`push/OnlineStateService`） |
| 会话列表缓存 | `conversation:{id}` | 私信 | 不变 |
| 通知未读计数 | `notification:unread:{userId}` | 通知 | **新增** |

需要在 [CacheKey.java](../infrastructure/redis-spring-boot-starter/src/main/java/com/weave/redis/constant/CacheKey.java) 加 `NOTIFICATION_UNREAD = "notification:unread"`。

`RedisUtil` 目前只有 `incrementHash`（[L219](../infrastructure/redis-spring-boot-starter/src/main/java/com/weave/redis/util/RedisUtil.java#L219)），没有普通计数器。两个选择：

- **A（推荐，零风险）**：通知域直接注入 `StringRedisTemplate`（`chat-service` 本来就已注入），用 `opsForValue().increment`；
- **B**：给 `RedisUtil` 加 `increment/decrement`，改动 starter，**必须 `mvn install`** 否则其他服务仍用 `.m2` 旧 jar。

---

## 10. 配置改动清单

| 文件 | 改动 |
| :--- | :--- |
| `services/message-service/pom.xml` | `artifactId` → `message-service` |
| `services/pom.xml:19` | module 改名 |
| `application.yml` | `spring.application.name: message-service`（其余不变） |
| `application-dev.yml` | `jdbc:...://localhost:3306/weave-message` |
| `gateway/application-route.yml` | 3 条新路由 + 删 2 条重复 |
| `deploy/docker-compose.yml:361` | 注释里的 `chat 4300+4302` → `message 4300+4302`（仅注释） |
| `README.md` | 服务一览（[:115](../README.md#L115)）、架构图（[:82](../README.md#L82)）、目录树（[:194](../README.md#L194)）、库表（[:283](../README.md#L283)）、API 概览（[:522](../README.md#L522)）、路线图 |
| `.idea/` / `*.iml` | IDE 自动生成，重新导入即可，不用手工改 |

> 全仓库检索确认：**没有任何其他服务通过 Feign 调用 chat-service**，也没有其他 Java 代码引用 `com.weave.chat`。改名的影响面被完整限制在"本模块 + 2 个 pom + 1 个网关配置 + 文档"。

---

## 11. 通知域设计要点（详见评估文档）

这里只列和"拆分"相关的部分，表结构、聚合策略、事件源细节见 [notification-evaluation.md](notification-evaluation.md)。

| 要点 | 结论 |
| :--- | :--- |
| 与私信的关系 | **完全独立**。私信不进通知表，红点 = 通知未读 + 会话未读两个独立来源 |
| 唯一写入入口 | `NotificationCreateConsumer`（`notification_create_queue` 单点消费），保证只落库一次 |
| 幂等 | `uk_dedup (user_id, type, biz_type, biz_id)` + `ON DUPLICATE KEY UPDATE` |
| 点赞聚合 | 靠上面这个唯一键，`actor_count` 累加，文案按计数重渲染 |
| 未读 | Redis 计数器加速，DB 为真源，“已读全部”时重算回写 |
| 推送顺序 | **先落库、事务提交、再发 MQ**（`afterCommit`），不能在事务里发 |
| 离线 | 不做离线推送，靠拉取兜底 |

---

## 12. 分阶段实施计划

> 核心原则：**改名和加功能分成两个独立的 PR**。改名阶段不碰任何业务逻辑，一旦出问题 `git revert` 就能回滚；加功能阶段只做新增，不动存量代码。

| 阶段 | 内容 | 验证点 | 工作量 |
| :--- | :--- | :--- | :--- |
| **P0 前置** | 建分支 `feature/message-service`；备份 `weave-chat`；记录当前路由/事件契约 | 备份可恢复 | 0.25d |
| **P1 纯改名** | `git mv services/chat-service services/message-service`；pom、包名、主类、Nacos 名、网关 `lb://message-service` | `mvn -DskipTests install` 通过；启动后 Nacos 出现 `message-service`；原有 `/api/chat/**` 仍通 | 0.5d |
| **P2 双域拆分** | 建 `im` / `notification`(空) / `push` / `common` 包；按 §4 迁移文件；拆 `SocketIOEventHandler`；`ImApiStatus` + `/api/im/**`；网关加兼容 `RewritePath` | 私信全链路回归：发消息 → 推送 → 未读 → 列表 → 已读；`/api/chat/**` 与 `/api/im/**` 都能通 | 0.5d |
| **P3 数据层** | 建 `weave-message`；`RENAME TABLE` 加 `im_` 前缀；改 `@TableName` 与 `MessageMapper` 原生 SQL；改 dev 库名 | 启动无 schema 报错；历史消息分页正常 | 0.5d |
| **P4 通知最小闭环** | `notification` 表 + VO + Service + 3 个 REST；接入**审核结果**这一个事件源 | 审核通过 → 用户通知列表可见；未读数正确；标记已读后归零 | 1.5d |
| **P5 推送 + 多实例** | `notification.push` fanout 拓扑；`notification:push` / `notification:unread`；顺手把私信改成 fanout | 起 2 个实例，连接在 A、事件在 B 产生 → A 收到；两个实例都收到广播 | 0.5d |
| **P6 互动通知 + 收尾** | 评论/回复、点赞聚合、关注接入；清理定时任务；单测；README/架构图/API 文档 | 点赞 100 次只产生 1 行且 `actor_count=100`；90 天清理任务生效 | 1.5d |
| | | **合计** | **≈5.5–6d** |

> 只想先落地"改名 + 拆分"的话，**P0–P3 就是 1.75 人天**，而且 P3 之后系统功能与现在完全等价。

### 回滚策略

| 阶段 | 回滚方式 |
| :--- | :--- |
| P1 / P2 | 纯结构改动，`git revert` 即可 |
| P3 | 反向 `RENAME TABLE` 回 `weave-chat`；保留旧库 7 天再删 |
| P4+ | 纯新增（新表、新路由、新队列），把路由删掉即可降级，不影响私信 |

---

## 13. 风险与规避

| 级别 | 风险 | 触发场景 | 规避 |
| :--- | :--- | :--- | :--- |
| 🔴 高 | 前端契约断裂 | 直接把 `/api/chat/**` 改成 `/api/im/**` | 兼容路由 + `RewritePath`，保留一个迭代；前端切完再删 |
| 🔴 高 | MQ 孤儿队列残留 | 改了常量但没清理 broker | 发布清单里加"删除 `chat_push_queue`"一步，先确认队列深度为 0 |
| 🟠 中 | Nacos 残留旧实例 | 改名后旧 `chat-service` 实例没下线，网关仍可能路由到它 | 先下旧实例，再上新的；Nacos 控制台确认只有一个 |
| 🟠 中 | 表重命名后原生 SQL 漏改 | `MessageMapper.selectLastN` 里硬编码了 `message` | 全仓库搜 ` message ` / `@TableName` 双重确认 |
| 🟠 中 | WebSocket 路由硬编码 | 网关写的是 `http://localhost:4302`（[:60-62](../gateway/src/main/resources/application-route.yml#L60-L62)），多实例网关下无法负载均衡 | **既有问题**，本次不扩大；文档标注"多实例部署需改为 host 路由或粘性会话" |
| 🟠 中 | 事务内发 MQ | 沿用现有 `@Transactional` 里 `mqUtil.push` 的写法 | 统一改成 `afterCommit` 再发 |
| 🟡 低 | manual ack 无 ack | 5 个服务都有这个问题 | 新消费者显式 `basicAck`；建议单独开一个 PR 修全仓库 |
| 🟡 低 | 包级边界靠人自觉 | 半年后又互相 import | ArchUnit 断言进测试 |
| 🟡 低 | IDE 缓存旧模块名 | `.idea/modules.xml`、`*.iml` | 重新 `mvn idea:idea` 或重开工程 |

---

## 14. 验收清单

**改名阶段（P1–P3）**

- [ ] `mvn -DskipTests install` 全绿
- [ ] 全仓库 `grep -ri "com.weave.chat"` 无结果（含 `docs/`）
- [ ] 全仓库 `grep -ri "chat-service"` 仅剩迁移脚本/历史文档中的说明性文字
- [ ] Nacos 服务列表只有 `message-service`，端口 4300 / 4302
- [ ] `/api/im/conversations`、`/api/chat/conversations` 都能返回 200
- [ ] `/socket.io` 握手成功，`message:send` → `message:push` 链路通
- [ ] `weave-message.im_message` 能查到历史数据
- [ ] RabbitMQ 上没有 `chat_push_queue`

**通知阶段（P4–P6）**

- [ ] 审核通过 / 驳回各产生 1 条 `AUDIT` 通知，未读数 +1
- [ ] 同一帖子被点赞 100 次 → 只有 1 行，`actor_count=100`
- [ ] 自己赞自己的帖子不产生通知
- [ ] 两个实例：连接在 A、事件在 B → A 收到 `notification:push`
- [ ] 标记已读后未读计数归零，DB 与 Redis 一致
- [ ] 事务回滚时不会推出"查不到的通知"
- [ ] 消费者失败进 DLQ，且日志可定位

---

## 15. 需要你拍板的点

| # | 问题 | 我的建议 |
| :--- | :--- | :--- |
| 1 | 一个服务两个域（A）还是两个独立工程（B）？ | **A**。B 的推送仍要回落，解耦收益不成立；但 A 已把拆分的缝留好 |
| 2 | 服务名用 `message-service`？ | **是**。备选 `inbox-service`（语义更准但不常见） |
| 3 | 表名要不要加 `im_` 前缀？ | **加**。数据库层能看见"两部分"，代价只有 4 处字符串 |
| 4 | `/api/chat/**` 要不要保兼容路由？ | **保一个迭代**，前端切完再删 |
| 5 | 要不要顺手修 fanout 广播？ | **要**。现在 README 宣称的"多实例推送"实际不成立，通知上线前必须修 |
| 6 | 私信事件名要不要改成 `im:*`？ | **不改**。前端零改动，收益为零 |

---

## 附：改动文件总览

| 类型 | 数量 | 说明 |
| :--- | :--- | :--- |
| 重命名 / 移动 | ~28 个 Java 文件 | 见 §4 |
| 拆分 | 1 → 4 | `SocketIOEventHandler` |
| 新增（通知域） | 8–10 个 Java 文件 | controller / service / mapper / entity / vo / enum / dto / consumer |
| 新增（共享层） | 4–5 个 | `ConnectionRegistry` / `ConnectionHandler` / `OnlineStateService` / `PushService` / `PushEvent` |
| 配置 | 4 个 | 2 个 pom、application.yml、application-dev.yml |
| 网关 | 1 个 | 3 条路由 + 删 2 条重复 |
| Starter | 2 个 | `MQueue` + `RabbitMQConfig`（+ `MQUtil`）、`CacheKey` |
| 数据 | 1 个脚本 | 建库 + 3 表重命名 + 1 张新表 |
| 文档 | 3–4 处 | README、本方案、通知评估、API 文档 |