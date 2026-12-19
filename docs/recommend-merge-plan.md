# recommend-service 合并进 user-service：方案备忘

> 状态：**待实施**（本文只记录决策和清单，代码未动）
> 一句话结论：**不做"纯计算 util"，把推荐整体并入 user-service**——算法抽成零依赖纯函数，取数 / 缓存 / 定时任务留在 user-service 里；`user_actions` 成为唯一事实源。

---

## 0. 结论速览

| 项 | 结论 |
| :--- | :--- |
| 形态 | 推荐并入 `user-service`，不再有独立进程；算法抽成纯函数类 |
| 服务数 | **-1**（`recommend-service` 删除） |
| 数据库 | **-1**（`weave-recommend` 删除，数据并入 `weave-user.user_actions`） |
| MQ | **-1 个消费者**（`post_action_queue_2` 与 DLQ 删除；生产者不感知，按 routing key 发） |
| 表 | `user_action` 与 `user_actions` 合并为一张 `weave-user.user_actions` |
| 对外路径 | **不变**：`/api/recommend/post`（网关 uri 改 `lb://user-service`） |
| 前端改动 | **零** |
| 回滚 | 保留 `recommend-service` 跑双写对账一周，确认后再删；Feign 切回即可回退 |
| 最大风险 | `user_actions` 索引缺失导致自连接全表扫（§5.1）；重复交互的时间戳语义变化（§5.2） |

---

## 1. 为什么不做"纯计算 util"

纯计算 util 只允许「入参 → 返回值」，不能含 `@Scheduled`、`@RabbitListener`、DataSource、Redis 写入。而推荐的三件必需品——行为数据、定时计算、缓存刷新——都是有状态的，必须有个宿主承载：

- **util 装不下数据**：CF 相似度靠 `user_action` 的 SQL 自连接，必须本地表；util 只能通过 Feign/跨库取数，自连接做不了。
- **util 会复制调度**：`@Scheduled` 热门刷新、`@RabbitListener` 行为消费一旦进 util，每个依赖方各跑一份——同一个 `hot:post:list` 被重复刷新、相似度算两遍、行为消息从单一消费者变成竞争消费者。
- **common 定位不对**：`common-spring-boot-starter` 是全体服务自动装配的底座，塞推荐进去等于给所有服务加依赖。

结论：util 化只解决"代码复用"，而这里要解决的是"数据归属 + 部署粒度"，必须靠合并。

---

## 2. 为什么宿主是 user-service（而不是 post-service）

1. **事实源在那儿**：`user_actions` 就在 user 库，由 [ActionServiceImpl](../services/user-service/src/main/java/com/weave/user/service/impl/ActionServiceImpl.java) 写入。
2. **post-service 没有行为数据**：它只有帖子统计计数（`view_count` / `like_count`…），没有 per-user 事实。放 post 只能二选一——Feign 拉全量行为（热门榜每 60s 一次，不可行）或建本地副本（冗余原样搬过来，白改）。
3. **算法不需要帖子数据**：推荐输入只有行为，输出只有 postId 列表；帖子详情是 post-service 自己查的。所以"数据由 post 和 user 提供"实际只需要 user 提供。
4. **前置条件已齐**：user-service 已有 `@EnableScheduling`（布隆对账在用）、Redis、MyBatis、RabbitMQ、Feign，零新增依赖。

---

## 3. 目标形态

```
post-service ──Feign /api/recommend/post──> user-service
                                             ├── RecommendAlgorithm        纯函数，零 Spring 依赖
                                             ├── RecommendService          取数 + Redis 读写
                                             ├── HotPostRefreshTask        @Scheduled 60s
                                             ├── SimilarityComputeTask     @Scheduled 每日 02:00
                                             └── user_actions              唯一事实源

Redis：hot:post:list（全站热门）、similar:post:{postId}（相似度）
MQ：post_action_queue_3 → user-service（唯一行为消费者）
```

---

## 4. 改造清单

### 4.1 新增（`services/user-service`，包 `com.weave.user.recommend`）

| 文件 | 来源 / 说明 |
| :--- | :--- |
| `RecommendAlgorithm` | 从 [RecommendServiceImpl](../services/recommend-service/src/main/java/com/weave/recommend/service/impl/RecommendServiceImpl.java) 抽出纯计算：权重映射、共现矩阵、余弦、候选打分、TopN 裁剪；不注入任何 bean，可直接单测 |
| `RecommendService` / `RecommendServiceImpl` | 取数 + 缓存编排，沿用现有实现，SQL 改到 `UserActionsMapper` |
| `RecommendProperties` | 从 [recommend-service 原样迁](../services/recommend-service/src/main/java/com/weave/recommend/config/RecommendProperties.java)，含 `recommend.*` 默认值 |
| `HotPostRefreshTask` | 原样迁；注意 `refresh-interval-ms` 只被 `@Scheduled` 占位符读取，不是 `RecommendProperties` 字段 |
| `SimilarityComputeTask` | 原样迁；cron `0 0 2 * * ?` |
| `RecommendController` | `@RequestMapping("/api/recommend")`，`GET /post?userId&limit` 返回 `List<Long>` |

### 4.2 改动

| 位置 | 改动 |
| :--- | :--- |
| `weave-user.user_actions` | 加索引 `(created_time, target_id, type)`，见 §5.1 |
| [UserActionMapper](../services/recommend-service/src/main/java/com/weave/recommend/mapper/UserActionMapper.java) 的 4 条聚合 SQL | `user_action` → `user_actions`，`post_id` → `target_id`，落到 user-service 的 `ActionMapper` 旁边 |
| [RecommendFeignClient](../services/post-service/src/main/java/com/weave/post/feign/RecommendFeignClient.java) | `name = "user-service"`，路径改 `/api/recommend/post`；fallback 保留（建议改兜底为按时间倒序，见 §6） |
| [application-route.yml](../gateway/src/main/resources/application-route.yml) | `/api/recommend/**` 的 `uri` 改 `lb://user-service` |
| `deploy/docker-compose.yml` | 删除 recommend 服务定义 |
| 测试 | 19 个测试随迁，改包名；`SimilarityComputeTaskTest` 是依赖真实环境的 `@SpringBootTest`，需单独决定去留 |

### 4.3 删除

- `services/recommend-service` 整个模块（[services/pom.xml](../services/pom.xml) 移除 `<module>`）
- `POST_ACTION_QUEUE_2` / `POST_ACTION_DLQ_2` 的 bean 与常量（先确认无其他引用）
- `weave-recommend` 库（数据迁移完成且对账通过之后）

---

## 5. 三个必须先解决的坑

### 5.1 索引（否则合并即退化）

热门聚合和共现自连接都按 `created_time` 过滤、按 `target_id` 分组，`user_actions` 现在很可能只有 `(user_id, target_id, type)` 唯一键：

```sql
ALTER TABLE `weave-user`.`user_actions`
  ADD INDEX `idx_created_target_type` (`created_time`, `target_id`, `type`);

-- 验证：应看到 type=range、key=idx_created_target_type、Extra 含 Using index
EXPLAIN SELECT target_id, SUM(CASE type WHEN 1 THEN 3 WHEN 2 THEN 5 WHEN 3 THEN 1 END) AS w
FROM `weave-user`.`user_actions`
WHERE type IN (1,2,3) AND created_time >= NOW() - INTERVAL 7 DAY
GROUP BY target_id ORDER BY w DESC LIMIT 500;
```

### 5.2 重复交互的时间戳语义

推荐侧是 `INSERT ... ON DUPLICATE KEY UPDATE created_time`（"最近一次交互"，供时间窗口用）；user 侧 [addRecord](../services/user-service/src/main/java/com/weave/user/service/impl/ActionServiceImpl.java) 是纯 insert，重复直接抛 `DuplicateKeyException` → `BusinessException`。合并后 CF 的"最近交互"依赖这个时间戳，必须改成 upsert 或加 `updated_time` 列。

> 影响面小：`addRecord` 目前只被 MQ 消费者调用，没有对外 API 依赖"重复即报错"这个信号。

### 5.3 历史数据迁移

```sql
-- 按 (user_id, target_id, type) 去重，created_time 取较新者
INSERT INTO `weave-user`.`user_actions` (user_id, target_id, type, created_time)
SELECT user_id, post_id, type, created_time FROM `weave-recommend`.`user_action`
ON DUPLICATE KEY UPDATE created_time = GREATEST(user_actions.created_time, VALUES(created_time));
```

注意：`user_actions.id` 是自增，不要迁 `id`；`ON DUPLICATE KEY` 依赖唯一键存在；MySQL 8.0.20+ 建议改用行别名写法替代 `VALUES()`。

---

## 6. 代价与叙事

- **user-service 变重**：CF 自连接 + 每 60s 热门聚合落在用户库上。需要配 `spring.task.scheduling.pool.size`、限制窗口天数；数据量上去后给推荐查询走只读从库。
- **可用性**：推荐/热门与 user-service 同生共死。现在 `RecommendFeignClient` 的 fallback 返回空列表 → `getRecommendPosts` 抛 `POST_NOT_FOUND`，建议顺手改成按时间倒序兜底，别让降级变成报错。
- **答辩叙事**：不要讲"少写了一个服务"，讲"推荐的数据、计算、缓存收敛到行为事实所在的服务，消除了跨服务数据搬运与双写"——数据亲和性（data affinity），比"多一个微服务"更站得住。

---

## 7. 落地顺序（每一步都可回滚）

1. **并行实现 + 双跑对账**：user-service 里实现推荐，保留 recommend-service，同一批 userId 比对两边返回是否一致。
2. **切 Feign 指向**：`RecommendFeignClient` 改 `user-service`，观察一天；有问题改回来即可。
3. **删除旧物**：确认无流量后删 `recommend-service`、`_2` 队列、`weave-recommend` 库。

---

## 8. 未决问题

- [ ] `user_actions` 的实际索引和唯一键是什么？（建表由实体推导，仓库里没有 DDL，需连库确认）
- [ ] 重复浏览目前是否会重复插行 / 卡在 unacked？合并前必须确认，否则 §5.2 的改法要连带修
- [ ] 相似度任务要不要保留？数据量小的时候每日全量自连接还行，帖子量上去后需要增量或采样
- [ ] 是否顺手把推荐结果的已删帖过滤补上（`getRecommendPosts` 目前会出空白卡片）