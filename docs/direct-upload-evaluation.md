# 资源上传改造为对象存储直传 · 方案评估

> 评估对象：`weave-backend` 当前基于 MinIO 的资源上传链路（user-service 头像、draft-service 草稿资源）
> 评估方式：静态代码/配置走查 + MinIO Java SDK 8.6.0 行为核对 + 前端调用链走查；**未做运行时验证**
> 结论：**建议改造，但限定范围、分阶段落地**。原评估建议「预签名 PUT + 临时前缀 + 确认转正」；最终按项目决策改为直传最终 Key（见下方实施调整），头像保留后端中转。
>
> **实施调整（最终决策）**：项目未采用「临时前缀 + 确认复制」，改为 **直传最终 Key `res/{userId}/{yyyyMM}/{uuid}.{ext}`**，保存草稿时做归属/大小/类型校验，并用 `draft_upload_record` 登记表 + 每日清理任务处理未引用文件。文件业务已抽到 `file-spring-boot-starter`，`minio-spring-boot-starter` 只保留 MinIO 客户端与原子操作。具体实现见 [direct-upload-usage.md](direct-upload-usage.md)。
>
> **本期后续追加（超出原评估范围）**：
> 1. **分片直传已实现**（原评估 §2.2 列为非目标）：超过 16MB 的文件走 `/api/draft/file/multipart/init|parts|complete|abort`，前端按服务端下发的 `partSize` 切片、按批申请分片 URL，`ETag` 由浏览器收集后回传提交。分片能力只存在于 `MinioAsyncClient`（8.6.0 的同步客户端没有公开 create/complete/abortMultipartUpload），因此 starter 里额外注册了一个异步客户端。
> 2. **头像也改为直传**（原评估 §4.5 建议保持中转）：`POST /api/user/avatar/presign` + `/api/user/avatar/confirm`，客户端裁切压缩后单次 PUT，confirm 时校验归属/大小/类型并写入 `user_info.avatar`，同时删除同用户前缀下的旧头像。**旧 multipart 头像接口与 `AvatarCompressUtil` 已删除。**
> 3. 顺带修复：前端头像预签名路径漂移（`/avatar/url(s)` → `/avatar`、`/avatar/batch`）；user-service 缺失的 `RelationService.cacheUserRelation` 导致模块编译失败。
>
> ⚠️ **本文档是历史评估记录，之后又发生了一次方向性调整（读路径收归）**：`file-spring-boot-starter` 已删除、
> `upload-service` 改名为 `file-service`、**所有资源的读 URL 改由 `GET /api/file/url` 与 `POST /api/file/urls`
> 统一签发**，原 `GET /api/post/file/url`、`GET /api/user/avatar`、`POST /api/user/avatar/batch` 已删除。
> 下文出现的这些旧路径、`file-spring-boot-starter`、以及 D3「读路径保持本地」等描述都是当时的决策，
> 最终形态以 [file-service.md](file-service.md) 与 [direct-upload-usage.md](direct-upload-usage.md) 为准。

---

## 0. 结论速览

| 问题 | 结论 |
| --- | --- |
| 是否值得改 | 值得。主要收益在大图/视频、后端带宽与内存、上传体验；头像直传收益很低 |
| 推荐技术 | 浏览器 `PUT` 预签名 URL 直传；需要"存储层硬性大小上限"时改用预签名 POST Policy |
| 改造范围 | draft-service 的草稿资源（图片/视频）；user-service 头像保持现状 |
| 接口变化 | 新增 presign/confirm + 分片四接口，**旧 multipart 接口（`/api/draft/file`、`/api/user/avatar/upload`）已删除** |
| 前端改造 | 新增独立上传客户端（进度/取消/重试）+ 客户端图片压缩；头像不动 |
| 部署前置 | MinIO 必须对浏览器可达：独立子域 + TLS + Bucket CORS + 生命周期规则 |
| 预估工作量 | 约 6–8.5 人天（不含视频分片续传） |
| 最大风险 | ①PUT 无法在存储层限制大小 ②CORS/域名/Host 配置 ③客户端压缩一致性 ④孤儿文件 |

**一句话**：如果只改头像，收益不足；如果目标是让草稿/帖子支持更大的图片和视频、把文件字节从网关和业务服务里彻底拿掉，这个改造方向是对的，而且前端编辑器尚未落地，现在改的迁移成本最低。

---

## 1. 现状盘点

### 1.1 现有链路

```
上传（现状）
浏览器 ──multipart──> Gateway(:80, JWT) ──> user-service(:4100) / draft-service(:4701)
                                                   │
                                                   ├─ Thumbnailator 压缩（图片，整个文件读进堆）
                                                   └─ MinioClient.putObject ──> MinIO(:9000)

读取（现状）
浏览器 ──GET 预签名接口──> 业务服务 ──(Redis 缓存 URL)──> 返回 presigned GET URL
浏览器 ──GET 该 URL──────────────────────────────────────> MinIO(:9000)
```

### 1.2 代码与配置事实

| # | 事实 | 位置 | 与直传改造的关系 |
| --- | --- | --- | --- |
| 1 | 上传由服务端中转，且服务端做图片压缩（头像 512×512、q0.6；普通图片仅质量压缩 q0.6、不缩放） | [FileServiceImpl.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/service/impl/FileServiceImpl.java#L38-L75) | 字节经过网关和服务；压缩需整图解码，批量上传堆内存放大 |
| 2 | 仅提供 GET 预签名，没有 PUT/POST 预签名能力 | [MinioUtil.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/util/MinioUtil.java#L122-L135) | 直传需要新增"签上传 URL"能力 |
| 3 | 上传接口只有两个：头像单文件、草稿多文件 | [UserInfoController.java](../services/user-service/src/main/java/com/weave/user/controller/UserInfoController.java#L94-L104)、[DraftFileController.java](../services/draft-service/src/main/java/com/weave/draft/controller/DraftFileController.java#L30-L35) | 改造面小，接口清晰 |
| 4 | post-service 只有"取预签名"接口，没有上传接口 | [PostFileController.java](../services/post-service/src/main/java/com/weave/post/controller/PostFileController.java#L29-L49) | 帖子资源实际来自草稿，上传只需改 draft-service |
| 5 | 单文件上限 10MB、请求上限 50MB（draft/post）；user 为 10MB/10MB | [draft application.yml](../services/draft-service/src/main/resources/application.yml#L52-L55)、[post application.yml](../services/post-service/src/main/resources/application.yml#L57-L60)、[user application.yml](../services/user-service/src/main/resources/application.yml#L38-L41) | 视频被卡在 10MB；直传可解除该限制 |
| 6 | 每个服务一个桶：`avatar`、`post`（draft 与 post 共用 `post` 桶） | [user dev](../services/user-service/src/main/resources/application-dev.yml#L20-L24)、[draft dev](../services/draft-service/src/main/resources/application-dev.yml#L16-L20)、[post dev](../services/post-service/src/main/resources/application-dev.yml#L20-L24) | 直传只需给 `post` 桶配置 CORS/生命周期 |
| 7 | 所有 `/api/**` 上传请求都要过网关 JWT；GET 用户/帖子接口在白名单 | [JwtFilter.java](../gateway/src/main/java/com/weave/gateway/filter/JwtFilter.java#L42-L80)、[whitelist](../gateway/src/main/resources/application-whitelist.yml#L8-L10) | presign 接口必须鉴权，且不能进白名单 |
| 8 | `deleteFile` 在全仓库无调用；替换资源只删 DB 行 | [FileService.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/service/FileService.java#L24-L29)、[DraftServiceImpl.java](../services/draft-service/src/main/java/com/weave/draft/service/impl/DraftServiceImpl.java#L98-L103) | 现在就在产生孤儿对象，直传会放大该问题 |
| 9 | 预签名 GET URL 被 Redis 缓存，TTL 固定 3600s（与传入的 `expiry` 无关）且再叠加 1–9s 随机偏移 | [FileServiceImpl.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/service/impl/FileServiceImpl.java#L87-L91)、[RedisCacheable.java](../infrastructure/redis-spring-boot-starter/src/main/java/com/weave/redis/annotation/RedisCacheable.java#L25-L28)、[RedisHelper.java](../infrastructure/redis-spring-boot-starter/src/main/java/com/weave/redis/util/handler/RedisHelper.java#L20-L23) | 若调用方传 `expiry < 3600`，会把已过期 URL 继续返回最多 1 小时；传 3600 也有尾部 1–9s 的 403 窗口（现存缺陷） |
| 10 | 前端 axios 全局超时 10s；上传用 FormData | [http.ts](../../weave-frontend/src/api/http.ts#L28-L31)、[draft.ts](../../weave-frontend/src/api/draft.ts#L40-L46)、[user.ts](../../weave-frontend/src/api/user.ts#L68-L72) | 大文件必然超时；直传需要独立上传客户端 |
| 11 | 前端未接线草稿上传（`uploadDraftImages` 无调用方），编辑器尚未落地 | [draft.ts](../../weave-frontend/src/api/draft.ts#L40-L46) | 现在定接口，前端迁移成本最低 |
| 12 | 前端头像预签名路径与后端不一致：前端调 `/api/user/avatar/url(s)`，后端只有 `/api/user/avatar`、`/api/user/avatar/batch` | [user.ts](../../weave-frontend/src/api/user.ts#L47-L65) vs [UserInfoController.java](../services/user-service/src/main/java/com/weave/user/controller/UserInfoController.java#L112-L129) | 疑似历史漂移的现存 404；改造时顺手对齐 OpenAPI |
| 13 | 头像裁切在浏览器完成（ImageCropper），上传只传裁切后的文件 | [MineSettings.vue](../../weave-frontend/src/views/mine/MineSettings.vue#L130-L153) | 头像若直传，客户端压缩几乎没有额外成本（但见 §4.5 的取舍） |

### 1.3 与直传相关的痛点

- **带宽与内存双耗**：每个字节都经过网关和业务服务；图片压缩会把整个文件解码成像素缓冲，批量上传时堆峰值可达单张的数十倍。虚拟线程只解决阻塞，不解决内存。
- **上限卡死视频**：10MB 限制导致视频只能很短；直接调大 `max-file-size` 只是把"传不上"变成"服务 OOM/网关超时"。
- **体验缺失**：无上传进度、无取消、10s 超时、失败重试靠用户手动重传。
- **同步压缩**：压缩在请求线程里做，上传越慢占用越久；MinIO 抖动会放大占用（虚拟线程缓解但非根治）。
- **存储治理缺失**：没有任何对象删除/生命周期，改稿、删草稿都会留下垃圾对象。
- **部署耦合**：`minio.endpoint` 同时承担"服务端操作"和"浏览器可访问 URL"两种职责；一旦配成内网地址，预签名 URL 在浏览器里不可用。

---

## 2. 改造目标与非目标

### 2.1 目标

1. 文件字节不经过 Gateway 和业务服务，浏览器直接写对象存储。
2. 业务服务只负责：鉴权、生成对象 Key、签发上传 URL、确认时校验归属/大小/类型、登记引用。
3. 支持更大的图片/视频上限、上传进度、取消、失败重试。
4. 读路径（预签名 GET）、DB 结构、草稿→审核→发布流程保持不变，可灰度回滚。

### 2.2 非目标（本期不做）

- 视频转码、封面抽帧、图片审核（可作为后续增强）。
- 分片续传（单文件 >200MB 再考虑）。
- 独立 `file-service`（当前只有两类上传，拆服务收益不足）。
- 头像直传（见 §4.5，建议保持后端中转）。

---

## 3. 方案选型

### 3.1 候选方案

- **A. 预签名 PUT 直传**：服务端用 `GetPresignedObjectUrlArgs(method=PUT)` 生成 URL，浏览器 `PUT` 原始字节。
- **B. 预签名 POST Policy**：服务端生成 `PostPolicy` 表单（含 `content-length-range`、精确 key、Content-Type 前缀条件），浏览器 `POST multipart/form-data`。
- **C. STS/临时凭证**：MinIO AssumeRole 或 OIDC 换临时凭证，浏览器 SDK 直连（可做分片、列举）。
- **D. 保持中转但优化**：不压缩、流式转发、提高上限、压缩异步化。

### 3.2 对比

| 维度 | A. 预签名 PUT | B. 预签名 POST Policy | C. STS 临时凭证 | D. 中转优化 |
| --- | --- | --- | --- | --- |
| 实现复杂度 | 低 | 中 | 高 | 低 |
| 上传进度/取消 | XHR 原生支持 | XHR 原生支持 | SDK 支持 | 受网关/客户端限制 |
| 存储层大小限制 | **不支持**（只能事后校验） | **支持** `content-length-range` | 依赖 IAM 策略 | 服务端 multipart 限制 |
| 存储层类型/Key 限制 | Content-Type 可签名绑定；Key 由 URL 固定 | Key/类型均可作为条件 | 依赖策略 | 服务端校验 |
| 断点续传 | 需自己做 multipart | 同 A | 最容易 | 不适用 |
| 安全边界 | URL 即能力，短 TTL + 归属校验 | 比 A 更强 | 最强但最复杂 | 传统服务端校验 |
| 服务端改造 | 小 | 中 | 大 | 小 |
| 适合场景 | 演示/中等规模、追求简单 | 有安全硬要求 | 超大文件/多租户 | MinIO 无法公网暴露时 |

### 3.3 选型结论

- **主选 A**：简单、浏览器兼容好、支持进度/取消、单次 PUT 可到 5GB（实际按配置限 200MB 左右），足够覆盖毕设场景。
- **B 作为安全增强备选**：如果评审要求"上传大小必须在存储层硬限制"，改用 B；MinIO Java SDK 8.6.0 的 `PostPolicy` 支持 `addContentLengthRangeCondition`、`addEqualsCondition("key", ...)`、`addStartsWithCondition("Content-Type", ...)`，可行但前端要改成 FormData、CORS 要允许 POST，工作量 +1–2 人天。
- **C 不推荐**：引入临时凭证生命周期、浏览器 SDK、IAM 策略，收益与复杂度不匹配。
- **D 作为降级**：若演示环境无法把 MinIO 暴露给浏览器，只能保留中转；此时建议至少做"视频不压缩 + 提高上限 + 流式转发"，但解决不了根本问题。
- **不建议把签名放在 Gateway**：网关是 WebFlux 边缘层，不持有存储凭证、也不该承载业务校验；签名逻辑应留在业务服务/starter 中。

---

## 4. 推荐方案设计

### 4.1 目标链路（A + 确认转正）

```
用户        前端                 draft-service                 MinIO
 │  选图/视频  │                        │                          │
 │───────────>│ 1) POST /file/presign  │                          │
 │            │───────────────────────>│ 鉴权 + 类型/大小预检       │
 │            │                        │ 生成 tmp/{userId}/{uuid}  │
 │            │<───────────────────────│ 返回 PUT URL + headers    │
 │            │ 2) PUT file ───────────────────────────────────────>│ 直传
 │            │<─────────────────────────────────────────────────── │ 200/204
 │            │ 3) POST /file/confirm  │                          │
 │            │───────────────────────>│ HEAD 校验 + copy 转正      │
 │            │                        │─────────────────────────>│ copy/remove
 │            │<───────────────────────│ 返回最终 objectName       │
 │  4) 保存草稿（沿用现有 saveDraft，路径即最终 objectName）        │
```

要点：

- 上传 URL 有效期短（建议 10 分钟），只覆盖一个对象 Key。
- 未确认的对象留在 `tmp/` 前缀，由桶生命周期自动清理。
- 确认时才把对象从 `tmp/` 复制到正式前缀，并删除临时对象；**确认接口幂等**（重复确认返回同一路径）。
- 最终路径写入现有的 `draft_resource.resource_path`，后续发布流程完全不用改。

### 4.2 接口契约

**① 申请上传 URL（批量）**

```http
POST /api/draft/file/presign
Authorization: Bearer <access_token>
Content-Type: application/json

{
  "files": [
    { "contentType": "image/jpeg", "size": 1834200 },
    { "contentType": "video/mp4", "size": 48231000 }
  ]
}
```

```json
{
  "code": 200,
  "data": {
    "items": [
      {
        "objectName": "tmp/1001/6f1c2d9e8a7b4c3d9e0f1a2b3c4d5e6f.jpg",
        "uploadUrl": "http://localhost:9000/post/tmp/1001/6f1c...jpg?X-Amz-Algorithm=...",
        "method": "PUT",
        "headers": { "Content-Type": "image/jpeg" },
        "expiresIn": 600
      }
    ]
  }
}
```

- `size` 只用于**预检**（提前给出友好错误），不作为可信依据。
- `objectName` 由服务端生成，客户端不得指定；扩展名由 `contentType` 映射，不信任原始文件名。
- `headers` 必须原样带回；`Content-Type` 会被纳入签名（见 §4.4）。

**② 确认转正（批量）**

```http
POST /api/draft/file/confirm
Authorization: Bearer <access_token>
Content-Type: application/json

{ "objectNames": ["tmp/1001/6f1c2d9e8a7b4c3d9e0f1a2b3c4d5e6f.jpg"] }
```

```json
{
  "code": 200,
  "data": {
    "items": [
      {
        "objectName": "tmp/1001/6f1c2d9e8a7b4c3d9e0f1a2b3c4d5e6f.jpg",
        "path": "res/202609/6f1c2d9e8a7b4c3d9e0f1a2b3c4d5e6f.jpg",
        "error": null
      }
    ]
  }
}
```

- 逐项返回结果；部分失败由前端只重试失败项（确认幂等，整体重试也安全）。
- `path` 即最终 `objectName`，前端放进编辑器/`DraftDto.resourcesPath`。

**③ 读取（保持不变）**

`GET /api/post/file/url?path=...`、`GET /api/post/file/url/batch?paths=...`、`POST /api/user/avatar/batch` 继续使用；老对象（根路径 `{uuid}.{ext}`）和新对象（`res/...`）都能按路径签名，无需数据迁移。

> 附带修复：把前端 `/api/user/avatar/url(s)` 与后端 `/avatar`、`/avatar/batch` 对齐，并重新生成 OpenAPI 类型。

### 4.3 对象 Key 规范

| 用途 | 桶 | Key 规则 | 说明 |
| --- | --- | --- | --- |
| 临时上传 | `post` | `tmp/{userId}/{uuid}.{ext}` | 生命周期 1 天自动清理；确认前不可见（业务不引用） |
| 正式资源 | `post` | `res/{yyyyMM}/{uuid}.{ext}` | 由 tmp Key 的 UUID 派生，确认时复制 |
| 头像（现状） | `avatar` | `{uuid}.{ext}` | 本期不动；如改直传可改为 `avatar/{userId}/{uuid}.{ext}` |

规则：

- 只用 UUID + 由服务端映射的扩展名，不使用用户文件名（规避路径穿越、双扩展名、Unicode 问题）。
- MIME→扩展名白名单：`image/jpeg→jpg`、`image/png→png`、`image/webp→webp`、`image/gif→gif`、`video/mp4→mp4`、`video/webm→webm`、`video/quicktime→mov`。
- 默认拒绝 SVG（可含脚本）、HTML、以及未知类型；拒绝时返回明确错误码。
- `res/` 前缀不含 userId，是为了让发布后的帖子资源与草稿解耦；归属通过 `draft_resource → draft.user_id` 追溯。

### 4.4 校验与安全模型

直传之后，浏览器绕过了网关，**预签名 URL 本身就是一张"能力凭证"**，安全模型要重新定义：

1. **Key 只能由服务端生成**：presign 请求体只接受类型/大小，绝不接受 objectName。
2. **身份来自网关注入的 Header**：`SecurityUtils.getCurrentUserId()` 取 userId，Key 前缀写入 userId；presign 接口必须是 POST/PUT 且不在白名单。
3. **确认时校验归属**：`objectName` 必须以 `tmp/{currentUserId}/` 开头、且不含 `.`/`..` 路径段，否则 403；`statObject` 不存在则 404（确认需在生命周期过期前完成）。
4. **确认时校验大小/类型**：`statObject` 的 `size()` 与 `contentType()` 必须符合白名单与上限；不合规则删除临时对象并报错。
5. **Content-Type 纳入签名**：`GetPresignedObjectUrlArgs.builder().extraHeaders(Map.of("Content-Type", contentType))`。8.6.0 的 `Signer.setPresignCanonicalRequest` 会把 `extraHeaders` 计入 `X-Amz-SignedHeaders`，客户端必须发送完全一致的 `Content-Type`，否则 403。这能防止"传 HTML 冒充图片"。
6. **大小限制的边界**：预签名 PUT **不支持**在存储层限制 body 大小（S3/MinIO 语义），所以：
   - 预检 `size`（客户端声明）+ 确认时 `statObject` 复核 + 超限即删除；
   - presign 限流（如 30 次/分钟/用户）+ 每日配额；
   - 把 `Content-Length` 也纳入签名在理论上可行，但浏览器不允许 JS 手动设置该头、chunked 传输也不带它，实际不可靠，不建议依赖；
   - 若要求硬限制，改用方案 B 的 `content-length-range`。
7. **可选的内容嗅探**：确认时读取对象前 16 字节校验魔数（JPEG/PNG/WebP/GIF/MP4/WebM），成本极低；头像如需保证 512×512，可在确认时只读图片头取尺寸（不整图解码）。
8. **限流与配额**：presign 走 Sentinel（网关已有）或 Redisson 计数器（draft-service 已用 Redisson）；单批文件数上限（如 9 个）。
9. **不泄露签名**：日志只记 objectName/userId/结果，不打印完整 URL（query 里有签名）。
10. **读路径的既有风险**：`GET /api/user/**`、`GET /api/post/**` 在白名单里，`/api/post/file/url` 可为任意已知 Key 签名。Key 是 UUID、不可枚举，当前可接受；若草稿要求严格私有，再在 confirm/读取时加归属校验（会牺牲"公开帖子匿名可读"的便利，需权衡）。

### 4.5 压缩策略（直传最大的功能取舍）

现状是**服务端**用 Thumbnailator 压缩，直传后服务端不碰字节，压缩必须前移或后置：

| 方案 | 做法 | 优点 | 缺点 |
| --- | --- | --- | --- |
| 客户端压缩（推荐） | Canvas/`createImageBitmap` 重编码：草稿图最长边 1600、quality 0.8；GIF 跳过保留动画 | 上传前就变小，省流量；重编码顺带去掉 EXIF/GPS | 可被恶意客户端绕过；Safari/HEIC 兼容性需处理 |
| 服务端异步再压缩 | 上传完成后 MQ 触发下载→压缩→覆盖 | 质量可控 | 又把字节拉回服务端，违背直传初衷；实现复杂 |
| 两者结合 | 客户端压缩 + 确认时校验尺寸（只读图片头） | 兼顾体验与底线 | 多一点服务端逻辑 |

**建议**：

- 草稿/帖子图片：客户端压缩（最长边 1600、q0.8），确认时可选校验尺寸上限；不保留原图（毕业设计场景够用）。
- **头像保留服务端中转**：文件小（10MB 上限足够）、需要强制的 512×512/q0.6、且上传与 `user_info.avatar` 更新在同一次请求里完成，直传只会多一次 confirm 和一次归属校验，收益很小。若后续要统一，再单独排期（+0.5–1 人天；客户端裁切后已拿到 Blob，压缩成本很低）。
- 视频：不压缩、不转码；客户端可抽一帧做封面（可选）。

### 4.6 孤儿文件与生命周期

现状已经在漏：`deleteDraft`/`replaceResources` 只删 DB 行，`deleteFile` 从未被调用。直传后新增两类垃圾：

1. **上传了但没确认**：留在 `tmp/`，由桶生命周期自动删除（如 1 天），无需业务代码。
2. **确认了但没保存草稿**：留在 `res/`，与现状"服务端上传了但没保存草稿"等价，不因直传而恶化。

建议：

- 给 `post` 桶加生命周期：前缀 `tmp/`，1 天过期；确认后对象在 `res/`，不命中该规则。
- 后续（非本期）用 MQ 异步删除：删草稿/删帖子/替换资源时发消息，消费者删对应对象；这样 `draft_resource` 与 `post_resource` 两边的引用都能覆盖。
- 不建议做"全桶扫描对账"：`draft_resource`（weave-draft）和 `post_resource`（weave-post）在两个库，跨服务对账成本高、收益低；`tmp/` 生命周期已经把最大的一类垃圾解决了。

### 4.7 前端改造

1. **独立上传客户端**：不要复用 `src/api/http.ts` 的 axios 实例（它有 JWT 注入、401 自动刷新/登出、10s 超时）。用 XHR 或裸 axios：
   - `timeout: 0`（或按文件大小动态，如 10 分钟）；
   - `onUploadProgress` 驱动进度条；
   - `AbortController` 支持取消；
   - 网络错误/5xx 指数退避重试；403（签名过期）重新 presign 后重试一次。
2. **不要给 MinIO 带 JWT**：上传请求不该带网关 Token，避免把令牌泄露给存储侧日志，也避免 CORS 复杂化。
3. **客户端压缩**：`createImageBitmap(file, { imageOrientation: 'from-image' })` + Canvas 重编码；JPEG/PNG/WebP 处理，GIF/SVG 跳过或拒绝；HEIC 给出明确提示（浏览器通常无法解码）。
4. **本地预览**：上传前用 `URL.createObjectURL(file)` 立即显示，不等服务端。
5. **并发控制**：2–3 个并行（浏览器同域连接数有限），其余排队。
6. **CSP**：如果以后加 CSP，`connect-src`/`img-src` 需要包含 MinIO 的 origin。
7. **类型对齐**：重新生成 OpenAPI 类型（`openapi.config.ts`），顺手修正 `/avatar/url(s)` 的路径漂移。

### 4.8 部署与运维

1. **公网可达的独立子域**：如 `https://files.example.com` → MinIO `:9000`，不要用路径前缀（`https://example.com/minio`），避免 SDK 路径拼接与签名路径不一致。
2. **预签名用独立 endpoint**：新增 `minio.public-endpoint`，用它构造一个"只用于签名"的 `MinioClient`（签名是本地计算，不需要网络可达）；`minio.endpoint` 继续用于 `stat/copy/remove`。两者分离后，内网地址不会再污染浏览器 URL。
3. **反向代理必须保留 Host 与协议**：`proxy_set_header Host $http_host`，不要改写路径/协议；否则签名校验失败（`SignatureDoesNotMatch`）。大文件关闭请求缓冲：`client_max_body_size 0; proxy_request_buffering off;`。
4. **Bucket CORS**：允许前端 origin、方法 `GET/PUT/POST/HEAD`、`AllowedHeaders: ["*"]`、`ExposeHeaders: ["ETag"]`。`Content-Type: image/*` 不是 CORS 简单头，必然触发预检，必须允许 `content-type`。
5. **静态资源与混内容**：HTTPS 页面不能直传 HTTP 存储；生产必须 TLS。演示用手机/局域网访问时，`MINIO_PUBLIC_ENDPOINT` 要写成局域网 IP，不能是 `localhost`（否则手机上的 localhost 指向手机自己）。
6. **区域**：MinIO 默认 `us-east-1`；若设置了 `MINIO_REGION`，SDK 也要配同样的 region，否则签名区域不匹配。
7. **可观测**：记录 presign/confirm 的成功率、耗时、字节数（从 `statObject` 取）、拒绝原因；不记录完整 URL。
8. **配置示例**：

```yaml
minio:
  endpoint: http://minio:9000              # 服务端内部操作
  public-endpoint: ${MINIO_PUBLIC_ENDPOINT:http://localhost:9000}  # 浏览器可达，用于签名
  access-key: ${MINIO_ACCESS_KEY}
  secret-key: ${MINIO_SECRET_KEY}
  bucket: ${MINIO_BUCKET}

weave:
  file:
    direct-upload:
      enabled: true
      presign-expiry: 10m
      max-image-size: 10MB
      max-video-size: 200MB
      max-files-per-batch: 9
      allowed-image-types: image/jpeg,image/png,image/webp,image/gif
      allowed-video-types: video/mp4,video/webm,video/quicktime
      tmp-prefix: tmp/
      final-prefix: res/
```

### 4.9 关键代码片段（改造示意，非最终实现）

**服务端签发 PUT URL**

```java
public String presignPut(String bucket, String objectName, String contentType, int expirySeconds) {
    return client.getPresignedObjectUrl(
            GetPresignedObjectUrlArgs.builder()
                    .method(Method.PUT)
                    .bucket(bucket)
                    .object(objectName)
                    .expiry(expirySeconds)
                    .extraHeaders(Map.of("Content-Type", contentType)) // 纳入签名，客户端必须原样发送
                    .build());
}
```

**确认：HEAD 校验 + 复制 + 删除**

```java
StatObjectResponse stat = client.statObject(
        StatObjectArgs.builder().bucket(bucket).object(tmpKey).build());

if (stat.size() > maxBytes || !allowedTypes.contains(stat.contentType())) {
    client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(tmpKey).build());
    throw new BusinessException(FILE_INVALID);
}

client.copyObject(CopyObjectArgs.builder()
        .bucket(bucket)
        .object(finalKey)
        .source(CopySource.builder().bucket(bucket).object(tmpKey).build())
        .build());

client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(tmpKey).build());
```

**备选：预签名 POST Policy（需要硬性大小限制时）**

```java
PostPolicy policy = new PostPolicy(bucket, ZonedDateTime.now().plusMinutes(10));
policy.addEqualsCondition("key", objectName);
policy.addContentLengthRangeCondition(0, maxBytes);
policy.addStartsWithCondition("Content-Type", "image/");
Map<String, String> formData = client.getPresignedPostFormData(policy);
// 前端 FormData：先放 formData 的所有字段，file 字段必须最后追加
```

**前端上传（进度/取消）**

```ts
export function uploadToStorage(
  url: string,
  file: File,
  headers: Record<string, string>,
  onProgress?: (percent: number) => void,
  signal?: AbortSignal,
): Promise<void> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open('PUT', url)
    Object.entries(headers).forEach(([k, v]) => xhr.setRequestHeader(k, v))
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) onProgress?.(Math.round((e.loaded / e.total) * 100))
    }
    xhr.onload = () =>
      xhr.status >= 200 && xhr.status < 300
        ? resolve()
        : reject(new Error(`upload failed: ${xhr.status}`))
    xhr.onerror = () => reject(new Error('network error'))
    xhr.onabort = () => reject(new DOMException('aborted', 'AbortError'))
    signal?.addEventListener('abort', () => xhr.abort())
    xhr.send(file)
  })
}
```

---

## 5. 风险清单

| # | 风险 | 影响 | 对策 |
| --- | --- | --- | --- |
| 1 | 浏览器访问不到 MinIO（endpoint 配成内网地址、localhost、端口不通） | 所有直传失败 | `public-endpoint` 独立配置；P0 阶段真机验证；部署检查清单 |
| 2 | CORS 未配置或预检失败 | 上传被浏览器拦截，控制台报 CORS | 桶级 CORS；允许 `content-type`；用 curl/浏览器双验证 |
| 3 | 反代改写 Host/协议/路径 | `SignatureDoesNotMatch` | 保留 `Host`、同协议、不改路径；独立子域 |
| 4 | PUT 无法在存储层限制大小 | 恶意用户传超大文件，占满存储/流量 | 确认时 HEAD 复核并删除；presign 限流 + 配额；必要时改 POST Policy |
| 5 | 客户端压缩可被绕过/画质不一致 | 大图、EXIF 残留、体验差异 | 白名单 + 尺寸/大小校验；关键资源（头像）保留服务端压缩 |
| 6 | Key 越权/覆盖 | 写到别人的对象、覆盖已有资源 | 服务端生成 Key、userId 前缀、UUID、确认时校验归属 |
| 7 | 孤儿文件 | 存储膨胀 | `tmp/` 生命周期；确认转正；后续 MQ 删除 |
| 8 | presign 被刷 | 大量无效 URL/探测 | 鉴权 + Sentinel/Redisson 限流 + 短 TTL |
| 9 | 签名过期/重试 | 大文件传到一半 403 | TTL 10 分钟；403 时重新 presign 重试一次 |
| 10 | 前端 10s 超时、无进度 | 大文件必失败 | 独立上传客户端 + 进度 + 取消 |
| 11 | 读缓存 TTL 与签名有效期脱钩（固定 3600s + 随机偏移） | 传短 `expiry` 时长时间返回 403 | 缓存 key 带上 `expiry`，TTL 取 `min(expiry, 3600) - 60s` 并关掉随机偏移；注解的 `expire` 是常量，需要改成编程式缓存或扩展注解 |
| 12 | 旧接口/类型漂移 | 回滚困难、前端报错 | 已删除旧 multipart 接口；OpenAPI 重新生成；仓库无 git，删除前需确认无调用方 |
| 13 | 内容安全 | SVG/HTML XSS、隐私 EXIF | 拒绝 SVG/HTML；客户端重编码去 EXIF；反代加 `X-Content-Type-Options: nosniff` |
| 14 | 观测不足 | 出问题难定位 | 结构化日志（不含 URL）+ 指标 + 拒绝原因分类 |

---

## 6. 代码改动清单

### 6.1 后端

| 文件/模块 | 改动 |
| --- | --- |
| [MinioConfig.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/config/MinioConfig.java) | 增加 `publicEndpoint`、`presignExpiry` 等 |
| [MinioAutoConfiguration.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/auto/MinioAutoConfiguration.java) | 按需创建"签名专用" `MinioClient`；注册上传服务 Bean |
| [MinioUtil.java](../infrastructure/minio-spring-boot-starter/src/main/java/com/weave/minio/util/MinioUtil.java) | 新增 `presignPut`、`statObject`、`copyObject`（`removeObject` 已有） |
| 新增 `FileUploadService`/`Impl` + DTO | Key 生成、类型/大小白名单、presign、confirm、幂等 |
| [DraftFileController.java](../services/draft-service/src/main/java/com/weave/draft/controller/DraftFileController.java) | 新增 `/presign`、`/confirm`；保留原 multipart 接口 |
| [DraftServiceImpl.java](../services/draft-service/src/main/java/com/weave/draft/service/impl/DraftServiceImpl.java) | 保存草稿时校验 `resourcesPath` 的归属/存在（可选） |
| `draft_resource` 表/实体 | 可选：增加 `size`、`content_type`、`created_time` 便于审计 |
| 配置 | 新增 `weave.file.direct-upload.*`；`public-endpoint` |
| 测试 | `MinioUtil`/`FileUploadService` 单测；Testcontainers MinIO 集成测试（可选） |

### 6.2 前端

| 文件 | 改动 |
| --- | --- |
| 新增 `src/utils/upload.ts` | XHR 上传：进度、取消、重试、超时 |
| 新增 `src/utils/image.ts` | Canvas 压缩（最长边/质量/方向/格式） |
| [draft.ts](../../weave-frontend/src/api/draft.ts) | 新增 `presignDraftFiles`、`confirmDraftFiles`；旧接口保留 |
| 编辑器组件（未落地） | 选图→压缩→presign→直传→confirm→写入 `resourcesPath` |
| [openapi.config.ts](../../weave-frontend/openapi.config.ts) | 重新生成类型；对齐 `/avatar/url(s)` |
| [MineSettings.vue](../../weave-frontend/src/views/mine/MineSettings.vue) | 本期不动（头像保留中转） |

### 6.3 基础设施

- `post` 桶 CORS 规则（见附录 B）。
- `post` 桶生命周期：`tmp/` 前缀 1 天过期。
- 反向代理（子域 + TLS + 保留 Host + 关闭请求缓冲）。
- 环境变量：`MINIO_PUBLIC_ENDPOINT`。
- README/部署文档更新。

---

## 7. 分期计划与工作量

| 阶段 | 内容 | 人天 |
| --- | --- | --- |
| P0 技术验证 | 本地桶配 CORS；浏览器 PUT 直传；确认 `public-endpoint`/Host/签名/预检四个点 | 0.5–1 |
| P1 starter 能力 | `presignPut`/`statObject`/`copyObject`、配置、Key 规则、白名单、单测 | 1–1.5 |
| P2 draft 接口 | presign/confirm、归属与大小类型校验、幂等、错误码 | 1 |
| P3 前端 | 上传客户端、图片压缩、进度/取消/重试、编辑器接入 | 2–3 |
| P4 部署 | CORS、生命周期、反代、环境变量、文档 | 0.5–1 |
| P5 加固与验收 | 限流、日志指标、安全用例、验收 | 1–1.5 |
| **合计** |  | **6–8.5** |
| 可选：头像直传 |  | +0.5–1 |
| 可选：视频分片续传 |  | +2–3 |

> 说明：如果草稿编辑器本来就要开发，P3 的一部分工作量属于"编辑器工作量"而非"改造增量"，实际增量可能只有 4–6 人天。

---

## 8. 验收标准

- [ ] 未登录调用 presign 返回 401；不在白名单。
- [ ] 不允许的类型/超限声明/超批量在 presign 阶段被拒绝，错误信息明确。
- [ ] 浏览器直传成功，对象 `Content-Type` 正确，`GET` 预签名可正常读取。
- [ ] 绕过前端直接构造请求：确认他人 `tmp/` 对象 → 403；确认不存在对象 → 404。
- [ ] 上传超大/伪造类型对象后 confirm 被拒绝且临时对象被删除。
- [ ] 重复 confirm 幂等，返回同一最终路径。
- [ ] `tmp/` 下未确认对象在生命周期内被清理。
- [ ] 旧对象（根路径 UUID Key）仍可读取；旧 multipart 接口已删除并返回 404。
- [ ] 100MB 视频上传有进度、可取消、失败可重试。
- [ ] CORS 预检通过；非允许 origin 被拒。
- [ ] 上传期间网关与业务服务不承载文件字节（带宽/内存指标验证）。
- [ ] 预签名 URL 缓存 TTL ≤ 签名有效期。
- [ ] 日志不含完整预签名 URL。

---

## 9. 备选与降级方案

1. **只改视频**：先只给视频做直传（收益最大、图片继续服务端压缩），范围更小，约 3–4 人天；缺点是两套上传逻辑并存。
2. **保持中转 + 优化**：提高 multipart 上限、视频不压缩、压缩异步化（MQ）、网关流式转发；不需要 CORS/公网存储，但带宽、超时、内存问题仍在，只适合"演示环境无法暴露 MinIO"。
3. **改用云对象存储（OSS/COS/S3）**：直传设计的接口与流程完全复用，只是 CORS/生命周期/预签名配置换成云厂商；适合论文里讨论"存储与计算分离"。
4. **独立 file-service**：多业务（社团封面、聊天图片等）都开始上传后再拆；现在拆属于过度设计。

---

## 10. 待确认的决策点

1. 头像本期是否也改直传？（建议否）
2. 是否要求"存储层硬性大小上限"？（是 → POST Policy，+1–2 人天）
3. 视频目标上限是多少？是否需要断点续传？
4. 演示/生产环境的 MinIO 公网域名、证书、CORS 由谁配置？
5. 是否接受"临时前缀 + 确认复制"多一次服务端操作？
6. 图片压缩参数（最长边 1600 / q0.8）与是否保留原图？
7. 是否给 `draft_resource` 增加 size/content_type 元数据？
8. 是否需要上传配额/审计（Redis 计数 + 日志）？

---

## 11. 断点续传评估（本轮新增）

### 11.1 问题定义

当前分片直传**支持分片级重试，但不支持会话级续传**：一旦刷新页面、关标签页、或离开编辑页，`uploadId` 与已传分片就"失联"，重新上传会从头开始。

这个缺口在什么条件下才有实际代价？

| 条件 | 现状 |
|---|---|
| 文件大小 | 单文件上限 200MB（`max-video-size`），分片 5MB → 最多约 40 片 |
| 网络 | 校园网/宿舍 WiFi，一次 200MB 传输中断概率不可忽略 |
| 中断后成本 | 从头重传，丢掉的可能是 150MB 已传数据 |
| 发生频率 | 每次上传都可能遇到，但毕设演示通常用几 MB 的样例素材 |

结论：**痛点是真实的，但不是高频的**；它是"体验缺陷"，不是"功能缺陷"。

### 11.2 三个候选

| 维度 | A. 不实现 | B. 自研续传 | C. 换 Uppy `@uppy/aws-s3` |
|---|---|---|---|
| 后端改动 | 0 | +1 接口（`GET /multipart/parts` 查已传分片）+ MinIO `listParts` 封装 | 重构为通用 signer：`init/complete` 改由浏览器直连 S3 协议 |
| 前端改动 | 0 | ~80 行（`sessionStorage` 存 `objectName/uploadId/fileFingerprint`，重入时查已传分片并跳过） | 删除 `upload.ts` 分片逻辑（~130 行），引入 Uppy 三包（几十 KB gzip），学习其插件/事件模型 |
| 续传正确性 | — | 需要处理：分片 ETag 复用、`uploadId` 过期（默认 7 天）、文件被改动后指纹失效、多标签页并发同一文件 | 库已验证，但依赖 MinIO 对"预签名 `POST ?uploads`"的兼容性（未实测） |
| 其它收益 | — | 无 | 并发池、5MiB/10000 片自动校正、上传队列 UI |
| 其它成本 | — | 新增状态机与单测；`uploadId` 泄漏要清理 | 后端"事前校验"退化为"保存时校验"；14 个分片单测作废；新协议联调 |
| 工作量 | 0 | 0.5–1 人天 | 2–3 人天 |
| 风险 | 中断后重传 | 状态机边界条件（指纹错配、多标签页） | 引入未验证的兼容点，且不可回退（仓库无 git） |

### 11.3 结论

**选 A（不实现），但做两件低成本补偿。**

理由：

1. **性价比不成立**。200MB / 5MB ≈ 40 片的量级下，"续传"节省的是一次重传（几分钟），而 B 方案要维护一套跨会话状态机 + 清理逻辑，C 方案要重做已通过测试的后端和前端。对毕设而言，这笔投入换不到对应的价值。
2. **B 的隐性复杂度远大于 80 行**。真正要处理的是：文件指纹（`name+size+lastModified` 不足以区分同名替换）、`uploadId` 过期后的降级、同一文件在多个标签页上传的互斥、`sessionStorage` 与真实会话状态的一致性。这些是"续传"这个词背后 80% 的成本。
3. **C 的收益不在续传**。Uppy 真正的价值是成熟的上传队列 UI 与多来源支持；如果将来"发布"要做成"多图 + 草稿箱 + 批量",那时再迁移才划算。现在迁移只是把已完成的实现推倒重来。

**两件补偿（各半天以内）**：

1. **显式提示**：中断后告知用户"上传已中断，需重新上传"，而不是静默从 0% 开始，让预期可控（已在 `ReleaseEdit.vue` 的进度卡片里体现错误态）。
2. **减小单文件体积**：视频目标上限从 200MB 收到 100MB（或前端对 MOV 提示转 MP4），把"中断损失"从 200MB 降到 100MB 以内——**这比实现续传便宜一个数量级**。

### 11.4 触发条件（什么时候该回来改这个决定）

- 单文件上限提到 500MB 以上，或
- 真实使用中出现"每次演示都要重传"的反馈，或
- 发布流程扩展为批量上传（>5 个文件同时传）

出现任一条，直接选 C（Uppy），不要再走 B——届时的迁移成本与现在相同，而 C 的能力储备更足。

---

## 附录 A：现状接口清单（改造前快照）

> 表中 `POST /api/user/avatar/upload` 与 `POST /api/draft/file` 是**改造前的服务端中转接口，现已删除**，保留在此仅作历史对照。

| 方法 | 路径 | 鉴权 | 行为 |
| --- | --- | --- | --- |
| POST | `/api/user/avatar/upload` | JWT | multipart 单图 → 512×512/q0.6 → `avatar` 桶 → 更新用户头像 |
| GET | `/api/user/avatar` | 白名单 | 按 path 返回预签名 GET URL |
| POST | `/api/user/avatar/batch` | JWT | 批量预签名 GET URL |
| POST | `/api/draft/file` | JWT（USER/OFFICER） | multipart 多文件 → 图片压缩/视频原样 → `post` 桶 |
| GET | `/api/post/file/url` | 白名单 | 按 path 返回预签名 GET URL（Redis 缓存） |
| GET | `/api/post/file/url/batch` | 白名单 | 批量预签名 GET URL |

## 附录 B：MinIO / Nginx 配置样例

**CORS（`post` 桶）**

```json
{
  "CORSRules": [
    {
      "AllowedOrigins": ["https://weave.example.com", "http://localhost:5173", "http://localhost"],
      "AllowedMethods": ["GET", "PUT", "POST", "HEAD"],
      "AllowedHeaders": ["*"],
      "ExposeHeaders": ["ETag", "x-amz-request-id"],
      "MaxAgeSeconds": 3000
    }
  ]
}
```

```bash
mc cors set local/post ./cors.json
mc cors info local/post
```

**生命周期（`tmp/` 前缀 1 天过期）**

```bash
mc ilm rule add local/post --prefix "tmp/" --expire-days 1
mc ilm rule ls local/post
```

**Nginx（独立子域 + TLS + 保留 Host）**

```nginx
server {
    listen 443 ssl;
    server_name files.example.com;

    client_max_body_size 0;

    location / {
        proxy_pass http://127.0.0.1:9000;
        proxy_set_header Host $http_host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_request_buffering off;
        proxy_buffering off;
        add_header X-Content-Type-Options nosniff always;
    }
}
```

> 注意：`proxy_set_header Host` 必须与浏览器实际发送的 Host 一致（含端口，若为非默认端口）；协议也要一致，否则预签名校验失败。

---

## 评估局限

- 本文基于仓库当前代码与配置的静态走查，未在真实浏览器 + MinIO 上做运行时验证；P0 阶段必须验证四个高风险点：**CORS 预检、Content-Type 签名、反向代理 Host、公网 endpoint 可达性**。
- 未做容量/成本测算：直传只改变"谁承担带宽"，不改变存储总量；若存储出口与用户网络较远，仍需 CDN。
