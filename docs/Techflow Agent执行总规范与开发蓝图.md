# TechFlow —— Coding Agent 执行总规范与全栈开发蓝图

**文档用途**：直接投喂给执行编码的 AI Agent（如 Cursor / Claude Code / Codex / Antigravity），作为全栈开发、自测、部署与验收的唯一执行依据。  
**配套契约文档**：`TechFlow_项目技术设计文档与接口规范.md`（数据库 16 张表 DDL 与全量 RESTful / SSE 接口字段以此为准）。  
**最终目标**：产出一个代码整洁、可一键运行、具备真实高并发/异步/检索/RAG/Agent 深度、且**适合写进 Java 后端/AI 应用开发实习简历**的高含金量开源项目。

---

## 一、给执行 Agent 的全局硬性约束（System Guardrails）

执行 Agent 在编写任何代码前，必须严格遵守以下规则：

1. **禁止跳过验收直接堆功能**：严格按 **M1 → M2 → M3 → M4 → M5** 顺序推进。每个里程碑完成后必须通过其对应的编译、启动与自测命令，并打 Git Tag（`v0.1.0` ~ `v0.5.0`），才能进入下一阶段。
2. **禁止伪造成功与静默吞异常**：
   - 严禁编写空的 `catch (Exception e) {}`。
   - 严禁在核心链路里用 `Thread.sleep()` 模拟成功或硬编码假数据返回。
   - 所有外部依赖（MySQL、Redis、RabbitMQ、ES、Qdrant、LLM API）失败必须抛出明确的 `BizException(ErrorCode.*)` 或记录带 `requestId` 的 `ERROR` 日志。
3. **禁止泄露敏感信息**：
   - JWT Secret、数据库密码、RabbitMQ 密码、LLM API Key、Embedding API Key **全部通过环境变量或 `.env` 注入**，Git 中只提交 `.env.example`。
   - 实体类 `SysUser.passwordHash` 禁止出现在任何 VO / JSON 响应中。
4. **严格的层次与对象隔离**：
   - Controller 层只负责参数校验（`@Valid`）、调用 Service、返回 `Result<T>`，禁止写 SQL 或复杂业务逻辑。
   - 强制区分 `Entity`（数据库表映射）、`DTO`（入参）、`VO`（出参），禁止直接将 Entity 返回给前端。
5. **数据库与并发底线**：
   - 所有 SQL 使用 MyBatis-Plus LambdaWrapper 或 `#{} ` 参数绑定，**严禁 `${}` 字符串拼接**。
   - 重复点赞、重复收藏、重复抢名额、重复消费 MQ 消息必须依靠 **数据库唯一索引** 兜底，不能只靠 Java `if` 判断。
   - 多表写操作必须加 `@Transactional(rollbackFor = Exception.class)`，且**禁止在长事务内调用 LLM API、ES 网络请求或发送 MQ**（MQ 发送使用 `TransactionSynchronizationManager.afterCommit` 或事务提交后发布）。
6. **AI / RAG 安全底线**：
   - Agent Tool Calling 中**绝不允许把 `userId` 暴露为 LLM 可填参数**；当前用户 ID 必须从 Spring Security `SecurityContextHolder` 注入。
   - RAG 向量检索必须强制带 Metadata 过滤：`scope == 'PUBLIC' || owner_id == currentUserId`。
   - Agent 单次对话最大工具调用轮次锁定为 `maxSteps = 4`，防止死循环消耗 Token。
7. **文档与可运行性**：
   - 每次引入新中间件（Redis / RabbitMQ / ES / Qdrant）时，同步更新 `docker/docker-compose.yml`、`.env.example` 与 `README.md`。
   - 保留 `search.engine=mysql|es` 配置开关，确保在低配环境未启动 ES 时系统仍能通过 MySQL 全文/模糊搜索降级运行。

---

## 二、锁定技术栈与版本矩阵（禁止随意混搭大版本）

| 层级 | 技术选型 | 锁定版本 / 建议范围 | 备注 |
| :--- | :--- | :--- | :--- |
| **Java / JDK** | Eclipse Temurin JDK | `21` (LTS) | 启用 Virtual Threads 可选 |
| **构建工具** | Maven | `3.9.x` | 统一在 `backend/pom.xml` 管理版本 |
| **后端框架** | Spring Boot | `3.3.x` | 兼容 Jakarta EE 与 Spring AI |
| **ORM** | MyBatis-Plus | `3.5.7+` (`mybatis-plus-spring-boot3-starter`) | 禁止误引 Boot 2 版本 |
| **安全认证** | Spring Security + JJWT | `6.x` + `io.jsonwebtoken:jjwt-* 0.12.6` | Access + Refresh 双 Token |
| **接口文档** | springdoc-openapi | `2.6.x` (`springdoc-openapi-starter-webmvc-ui`) | 访问 `/swagger-ui.html` |
| **本地缓存** | Caffeine | `3.1.x` | M2 多实例 L1 缓存使用 |
| **数据库** | MySQL | `8.0` | 字符集 `utf8mb4` |
| **缓存与锁** | Redis | `7.2-alpine` | `spring-boot-starter-data-redis` (Lettuce) |
| **消息队列** | RabbitMQ | `3.13-management-alpine` | 开启 Publisher Confirm + 手动 ACK |
| **搜索引擎** | Elasticsearch | `8.13.x` + `analysis-ik` 插件 | 生产/4C8G 环境限堆内存 `1g` |
| **AI 框架** | Spring AI | `1.0.x` (OpenAI 兼容协议) | 兼容 DeepSeek / 通义千问 / OpenAI / Ollama |
| **向量数据库** | Qdrant | `1.10+` (`spring-ai-qdrant-store`) | 轻量、支持 Metadata 过滤、内存占用远低于 Milvus |
| **文档解析** | Apache Tika / PDFBox | `spring-ai-tika-document-reader` | 解析 PDF / MD / TXT |
| **前端框架** | Vue 3 + Vite + TypeScript | Vue `3.5+` / Vite `5.x` / TS `5.x` | 组合式 API `<script setup lang="ts">` |
| **前端组件与状态** | Element Plus + Pinia + Axios | 最新稳定版 | Markdown 渲染使用 `markdown-it` + `dompurify` |
| **容器与代理** | Docker Compose + Nginx | Nginx `1.27-alpine` | SSE 路径必须关闭 `proxy_buffering` |

> **关键版本提示**：执行 Agent 在生成 `pom.xml` 后，应先运行 `mvn -DskipTests compile` 确认所有依赖可正常解析；如 Spring AI BOM 与 Spring Boot 小版本存在冲突，以 Spring AI 官方兼容的 Spring Boot 3.3.x / 3.4.x 补丁版本为准并在 README 中记录。

---

## 三、标准项目目录与关键类清单

```text
TechFlow/
├── .env.example                       # 环境变量模板（含占位符）
├── .gitignore                         # 忽略 .env, target/, node_modules/, uploads/
├── README.md                          # 项目说明、架构图、启动命令、压测对比
├── backend/
│   ├── pom.xml
│   ├── Dockerfile                     # 多阶段构建（maven build -> temurin:21-jre）
│   └── src/
│       ├── main/java/com/techflow/
│       │   ├── TechFlowApplication.java
│       │   ├── common/
│       │   │   ├── api/               # Result.java, PageResult.java, ErrorCode.java
│       │   │   ├── exception/         # BizException.java, GlobalExceptionHandler.java
│       │   │   ├── filter/            # RequestIdFilter.java
│       │   │   ├── annotation/        # RateLimit.java, Idempotent.java
│       │   │   ├── aspect/            # RateLimitAspect.java, IdempotentAspect.java
│       │   │   └── util/              # SecurityUtils.java, RedisKeyBuilder.java
│       │   ├── config/
│       │   │   ├── SecurityConfig.java
│       │   │   ├── JwtAuthFilter.java
│       │   │   ├── RedisConfig.java
│       │   │   ├── CaffeineConfig.java
│       │   │   ├── RabbitConfig.java
│       │   │   ├── ElasticsearchConfig.java
│       │   │   ├── MybatisPlusConfig.java
│       │   │   ├── OpenApiConfig.java
│       │   │   └── SpringAiConfig.java
│       │   └── module/
│       │       ├── auth/              # AuthController, AuthService, JwtTokenProvider
│       │       ├── user/              # UserController, UserService, SysUser, UserMapper
│       │       ├── article/           # ArticleController, CategoryController, ArticleService, ArticleCacheService
│       │       ├── interaction/       # InteractionController, CommentController, Like/Fav/Comment Service
│       │       ├── search/            # SearchController, SearchService (MysqlSearchImpl / EsSearchImpl)
│       │       ├── campaign/          # CampaignController, CampaignService, CampaignLuaService
│       │       ├── behavior/          # BehaviorController, BehaviorService, RecommendController, RecommendService
│       │       ├── notification/      # NotificationController, NotificationService
│       │       ├── mq/                # MqProducer, ArticleEsConsumer, NotifyConsumer, RecConsumer, CampaignClaimConsumer, MqConsumeLogMapper
│       │       ├── ai/                # KbController, KbService, AiChatController, AiSessionService, RagService, TechFlowTools
│       │       └── admin/             # AdminController, AdminService
│       ├── main/resources/
│       │   ├── application.yml
│       │   ├── application-dev.yml
│       │   ├── application-prod.yml
│       │   ├── lua/
│       │   │   ├── claim_quota.lua
│       │   │   └── sliding_window_rate_limit.lua
│       │   └── mapper/                # 仅放复杂联表/统计 XML
│       └── test/java/com/techflow/    # 单元测试与 Testcontainers/Mock 集成测试
├── frontend/
│   ├── package.json
│   ├── vite.config.ts
│   ├── Dockerfile
│   └── src/
│       ├── api/                       # http.ts (Axios拦截+无感刷新), sse.ts, auth.ts, article.ts, ai.ts, campaign.ts
│       ├── router/index.ts
│       ├── stores/user.ts
│       ├── components/                # ArticleCard, CommentTree, MarkdownViewer, SseChatPanel
│       └── views/
│           ├── HomeView.vue           # 文章列表、分类筛选、热度榜、搜索框、推荐Tab
│           ├── LoginView.vue          # 登录/注册切换
│           ├── ArticleDetailView.vue  # 详情、点赞收藏、二级评论、阅读时长上报
│           ├── ArticleEditorView.vue  # Markdown 写作/编辑
│           ├── SearchView.vue         # 高亮搜索结果页
│           ├── CampaignView.vue       # 限量活动抢领与我的凭证码
│           ├── KnowledgeBaseView.vue  # PDF/MD/TXT 上传、解析状态轮询、删除
│           ├── AiAssistantView.vue    # Chat / RAG / Agent 流式问答、引用溯源与工具调用折叠卡片
│           ├── ProfileView.vue        # 个人资料、收藏夹、学习记录、站内通知
│           └── AdminView.vue          # 用户、分类、活动创建与看板概览
├── docker/
│   ├── docker-compose.yml             # profiles: core (mysql+redis+mq) / full (+es+qdrant)
│   ├── mysql/
│   │   ├── 01_schema.sql              # 完整 16 张表 DDL
│   │   └── 02_seed.sql                # 初始管理员、分类、标签、5篇种子文章、1个演示活动
│   └── nginx/nginx.conf
├── scripts/
│   ├── k6_or_jmeter/                  # 压测脚本（详情无缓存/有缓存、抢名额、搜索）
│   └── verify_m1_to_m5.ps1            # 或 .sh 冒烟验收脚本
└── docs/
    ├── architecture.md
    ├── interview-guide.md
    └── benchmark-report.md            # 真实压测后填入数据
```

---

## 四、环境变量模板（`.env.example`）

Agent 必须在仓库根目录创建 `.env.example`，后端所有敏感项与开关均从中读取：

```dotenv
# 基础环境
SPRING_PROFILES_ACTIVE=dev
SERVER_PORT=8080

# MySQL
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_DATABASE=techflow
MYSQL_USER=techflow
MYSQL_PASSWORD=change_me_mysql_pwd
MYSQL_ROOT_PASSWORD=change_me_root_pwd

# Redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_PASSWORD=

# RabbitMQ
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USER=techflow
RABBITMQ_PASSWORD=change_me_mq_pwd

# 搜索策略: mysql | es
SEARCH_ENGINE=mysql
ES_URIS=http://localhost:9200

# JWT 安全密钥（至少 32 字节 Base64 或随机长字符串）
JWT_SECRET=replace_with_at_least_32_bytes_random_secret_key
JWT_ACCESS_TTL_SECONDS=7200
JWT_REFRESH_TTL_SECONDS=604800

# AI / LLM（OpenAI 兼容接口，如 DeepSeek / 通义千问 / OpenAI）
LLM_BASE_URL=https://api.openai.com
LLM_API_KEY=sk-replace-me
LLM_CHAT_MODEL=gpt-4o-mini
EMBEDDING_BASE_URL=https://api.openai.com
EMBEDDING_API_KEY=sk-replace-me
EMBEDDING_MODEL=text-embedding-3-small

# Qdrant 向量数据库
QDRANT_HOST=localhost
QDRANT_PORT=6334
QDRANT_API_KEY=
QDRANT_COLLECTION=techflow_kb_chunks

# 文件上传
UPLOAD_DIR=./uploads
MAX_UPLOAD_MB=20

# 初始化管理员密码（仅用于 seed 或启动初始化）
INIT_ADMIN_USERNAME=admin
INIT_ADMIN_PASSWORD=AdminChangeMe123!
```

---

## 五、核心工程模块详细实现规范

### 5.1 统一返回、异常与追踪规范

- `RequestIdFilter`：优先读取请求头 `X-Request-Id`，为空则生成 `req_` + 12位短 UUID，写入 `MDC("requestId")` 与响应头 `X-Request-Id`，`finally` 中必须执行 `MDC.clear()`。
- `Result<T>` 固定字段：`code`、`message`、`data`、`requestId`、`timestamp`。
- `GlobalExceptionHandler` 必须捕获：
  - `BizException` → 对应 HTTP 状态码与业务 `code`
  - `MethodArgumentNotValidException` / `BindException` → HTTP `400`, `code = 40001`, 拼装字段错误明细
  - `AccessDeniedException` → HTTP `403`, `code = 40301`
  - `AuthenticationException` → HTTP `401`, `code = 40101`
  - `DuplicateKeyException` → HTTP `409`, `code = 40902`
  - `Exception` → HTTP `500`, `code = 50001`（日志打印完整堆栈，响应体绝不暴露内部堆栈）

### 5.2 Spring Security + 双 Token 无感刷新规范

- 无状态会话：`SessionCreationPolicy.STATELESS`，关闭 CSRF（纯 Bearer Token 模式）。
- JWT Claims 必须包含：`sub` (`userId`)、`username`、`role`、`jti` (UUID)、`typ` (`access` | `refresh`)、`iat`、`exp`。
- 登出逻辑：将 `accessToken` 的 `jti` 写入 `tf:auth:blacklist:{jti}`（TTL = 剩余过期秒数），同时删除 `tf:auth:refresh:{userId}`。
- 前端 Axios 响应拦截器遇到 `40101` 时：
  1. 若正在刷新 Token，挂起后续请求至队列。
  2. 用 `refreshToken` 调 `POST /api/v1/auth/refresh` 换取新双 Token。
  3. 刷新成功则重放队列请求；刷新失败（如 `40102`）则清空 Pinia 登录态并跳转 `/login`。

### 5.3 多级缓存（Caffeine + Redis）与一致性规范

- 读取文章详情 `GET /api/v1/articles/{id}` 的严格顺序：
  1. 查 **L1 Caffeine**（启用开关 `cache.l1.enabled=true`，`maximumSize=1000`，`expireAfterWrite=60s`）。
  2. 未命中则查 **L2 Redis**（`tf:article:detail:{id}`）：
     - 若值为 `"__NULL__"`，直接抛出 `40401`（**防穿透**）。
     - 若命中 JSON，回填 L1 并返回。
  3. 仍未命中则尝试获取互斥锁 `tf:lock:article:{id}`（`SET NX PX 10000`，**防击穿**）：
     - 抢锁成功：查 MySQL；不存在则写 `"__NULL__"`（TTL `120s`）；存在则写 JSON（TTL `1800s + rand(0..300s)`，**防雪崩**），回填 L1，最后用 Lua 脚本校验锁 value 后释放锁。
     - 抢锁失败：休眠 `50ms` 后重试读取 Redis（最多 3 次），仍失败则降级直查或抛繁忙提示。
- 更新/删除文章时：
  1. 先更新 MySQL（事务提交后执行以下步骤）。
  2. 删除 Redis `tf:article:detail:{id}`。
  3. 通过 Redis Pub/Sub 向频道 `tf:channel:cache:evict` 发布 `articleId`，所有实例监听后执行 `caffeineCache.invalidate(id)`。

### 5.4 高并发限量活动（Lua + RabbitMQ + 乐观锁）

- 管理员创建活动或后台预热时，将 `remaining_quota` 写入 `tf:campaign:stock:{id}`。
- 用户调用 `POST /api/v1/campaigns/{id}/claim` 时：
  1. 接口先经 `@RateLimit(key = "user", limit = 3, windowSeconds = 1)` 限流。
  2. 执行 `claim_quota.lua`：校验 `SISMEMBER` 去重 -> 校验库存 `> 0` -> `DECR` 扣减 -> `SADD` 记录用户。
  3. Lua 返回 `1` 后，立即生成 `msgId` 投递至 `tf.campaign.exchange` (`routingKey = campaign.claim`)，返回 HTTP `200` + `claimStatus: "PROCESSING"`。
  4. **消费者 `CampaignClaimConsumer`**：
     - 幂等校验 `mq_consume_log(msg_id, 'campaign-claim-consumer')`。
     - 事务内执行 `UPDATE campaign SET remaining_quota = remaining_quota - 1, version = version + 1 WHERE id = ? AND remaining_quota > 0` 并插入 `campaign_claim`（唯一索引 `uk_campaign_user` 兜底，生成 UUID 凭证码 `claim_code`）。
     - 同时写入一条 `CAMPAIGN` 站内通知给该用户。
     - 异常重试 3 次后入 DLQ，并记录告警日志。

### 5.5 Spring AI + RAG + Agent 工具调用实现规范

- **RAG 文档入库链路**：
  1. `POST /api/v1/kb/documents` 校验扩展名（`.pdf`/`.md`/`.txt`）和大小（≤20MB），保存到 `${UPLOAD_DIR}`（UUID 重命名防止路径穿越），写入 `kb_document`（`parse_status = 'PENDING'`）。
  2. 提交异步任务（或发 MQ 消息）解析文件：状态改 `INDEXING` -> Tika/PDFBox 提取文本 -> `TokenTextSplitter(chunkSize=600, minChunkSizeChars=200, overlap=100)` 切分 -> 每块写入 Metadata：`{ document_id, owner_id, scope, file_name, chunk_index }` -> 批量写入 Qdrant -> 回写 `kb_document.chunk_count` 与 `parse_status = 'READY'`。失败则记录 `FAILED` 与 `error_msg`。
- **RAG 检索与权限隔离**：
  - 使用 Qdrant FilterExpression，强制拼装 `(scope == 'PUBLIC') OR (owner_id == currentUserId)`，严禁仅靠 Prompt 限制权限。
  - 每次返回最多 `topK = 5` 个片段，通过 SSE `event: citation` 先推送给前端，再让 LLM 流式输出答案并标注 `[1]`, `[2]`。
- **Agent 工具（`@Tool` / Function Bean，共 5 个）**：
  - `searchArticles(query, categoryId, topK)`
  - `getArticleDetail(articleId)`
  - `searchKnowledgeBase(query, scope, topK)`
  - `getUserLearningHistory(days, limit)`（内部调用 `SecurityUtils.getCurrentUserId()`，方法参数不含 `userId`）
  - `recommendArticles(topic, limit)`
- **SSE 流式协议**：严格按照配套契约文档输出 `meta`、`tool_start`、`tool_result`、`citation`、`delta`、`done`、`error` 七类事件，前端可实时渲染“正在调用工具...”折叠卡片与引用来源角标。

---

## 六、Agent 分阶段执行工单（M1 → M5）

执行 Agent 请严格按以下工单顺序开发，**每完成一个工单必须跑通验收命令后再汇报并进入下一工单**。

### 工单 M1：核心 Web、认证权限与最小可用前端（Tag: `v0.1.0`）

- **范围**：初始化 `backend/`、`frontend/`、`docker/docker-compose.yml`（仅 `mysql`）、`01_schema.sql`、`02_seed.sql`；完成 `common/` 基础框架、Auth/User/Article/Category/Interaction/Admin 最小管理接口与 Vue 3 四个基础页面（登录、列表、详情、编辑）。
- **必须实现的细节**：
  - `02_seed.sql` 内置 1 个管理员账号（BCrypt）、4 个技术分类（后端、中间件、数据库、AI工程）、10 个标签、5 篇高质量示例技术文章、1 个演示限量活动。
  - 实现点赞/收藏唯一索引幂等 + 计数同步更新。
- **验收门禁**：
  1. `mvn test` 通过（至少包含：JWT 解析测试、文章分页测试、重复点赞幂等测试）。
  2. `npm run build` 无 TypeScript 编译错误。
  3. 冒烟验证：未登录调 `/api/v1/users/me` → `40101`；普通用户调 `/api/v1/admin/users` → `40301`；登录发文章/点赞5次（库中仅1条）/发表二级评论均正常。

### 工单 M2：Redis 多级缓存、防穿透击穿雪崩与高并发抢名额（Tag: `v0.2.0`）

- **范围**：`docker-compose.yml` 增加 `redis`；实现 `ArticleCacheService`（L1 Caffeine + L2 Redis + 空值缓存 + 互斥锁 + 随机 TTL + Pub/Sub 失效）、`ZSet` 热门榜、`HyperLogLog` 日 UV、`@RateLimit` 注解切面、`claim_quota.lua` + `CampaignService`。
- **必须实现的细节**：
  - 在 M2 阶段若尚未接入 RabbitMQ，可先用 Spring 事件或直接预留 `CampaignClaimPublisher` 接口（在 M3 切换为 RabbitMQ 实现）。
  - 添加单元测试/并发测试（`CountDownLatch` + `ExecutorService` 模拟 200 线程抢 20 个名额）。
- **验收门禁**：
  1. 并发测试验证：**最终成功人数 == 20，剩余库存 == 0，无负数、无重复领取**。
  2. 查询不存在文章 ID（如 `999999`）两次：第一次查库并写入 `__NULL__`，第二次命中缓存直接返回 `40401`。

### 工单 M3：RabbitMQ 异步解耦、可靠性机制与全文检索（Tag: `v0.3.0`）

- **范围**：`docker-compose.yml` 增加 `rabbitmq` 与可选 `elasticsearch`（使用 `profiles: ["full"]`）；实现 `RabbitConfig`（Topic/Direct/DLX/Retry/Confirm/Manual ACK）、`mq_consume_log` 幂等、站内通知中心、ES 索引初始化与 `ik_max_word` 高亮搜索 + `MysqlSearchImpl` 降级切换。
- **必须实现的细节**：
  - 启动时若 `SEARCH_ENGINE=es` 且索引 `tf_articles_v1` 不存在，自动创建索引并绑定别名 `tf_articles`。
  - 模拟同一 `msgId` 重复投递两次时，消费者第二次跳过业务处理，站内信与数据库计数不重复增加。
- **验收门禁**：
  1. 发布文章时日志可确认异步投递了 MQ，ES 搜索可高亮命中标题/摘要。
  2. 切换 `SEARCH_ENGINE=mysql` 重启后端，搜索接口仍正常返回（响应体 `engine: "mysql"`）。

### 工单 M4：Spring AI、RAG 知识库与 Tool Calling Agent（Tag: `v0.4.0`）

- **范围**：`docker-compose.yml` 增加 `qdrant`；实现 `kb_document` 上传解析切片入库、强制权限过滤向量检索、5 个 Agent 工具、`/api/v1/ai/chat/stream` SSE 流式接口；完成前端 `KnowledgeBaseView.vue`、`AiAssistantView.vue`（含工具调用过程折叠卡片与引用角标）。
- **必须实现的细节**：
  - 向量检索必须写一个安全测试：用户 A 上传私有文档后，用户 B 调用 RAG 检索绝对查不到用户 A 的文档片段。
  - 若外部 LLM API Key 未配置，返回清晰的 `50301` 业务错误并在 UI 友好提示，绝不崩溃或假造回答。
- **验收门禁**：
  1. 上传一份 `.md` 技术笔记后，状态从 `PENDING -> INDEXING -> READY`。
  2. 提问“根据我最近的学习记录，推荐 3 篇 Redis 文章并制定 3 天学习计划”，SSE 依次收到 `meta`、`tool_start`、`tool_result`、`citation`、`delta`、`done`。

### 工单 M5：行为推荐、Docker 一键部署、Nginx 与压测脚本（Tag: `v0.5.0`）

- **范围**：补齐 `user_behavior` 上报与 `RecommendService`（标签兴趣 0.5 + 热度 0.3 + 新鲜度 0.2）、`AdminView.vue` 看板（含 DLQ 堆积数占位/查询）、`backend/Dockerfile`、`frontend/Dockerfile`、`docker/nginx/nginx.conf`（SSE 关闭缓冲）、`scripts/k6_or_jmeter/` 压测脚本、完整 `README.md` 与 `docs/architecture.md`。
- **验收门禁**：
  1. `docker compose --profile core up -d --build` 可干净拉起核心栈并正常访问前端与后端 API。
  2. 跑通压测脚本（文章详情无缓存 vs Redis、抢名额、搜索），把**真实测量数据**写入 `docs/benchmark-report.md` 与 `README.md`。

---

## 七、简历价值对齐与面试自检清单

当执行 Agent 完成后，**你本人必须能脱离 AI 解释以下 6 个核心设计点**，这样项目才真正属于你、在实习面试中扛得住追问：

| 简历亮点模块 | 面试高频追问（自检用） |
| :--- | :--- |
| **JWT 双 Token + RBAC** | 为什么用 Access + Refresh 双 Token？登出后 JWT 还没过期怎么让它立刻失效？（Redis 黑名单） |
| **Caffeine + Redis 二级缓存** | 为什么不直接全放 Redis？先更新 DB 还是先删缓存？多实例之间怎么保证 Caffeine 一致性？（Redis Pub/Sub） |
| **高并发抢名额（Lua + MQ）** | 为什么扣库存必须用 Lua 脚本而不是 Java 里先 GET 再 DECR？MQ 落库失败了 Redis 和 MySQL 不一致怎么办？（DLQ + 对账补偿） |
| **RabbitMQ 可靠性与幂等** | 从生产者到消费者有哪些环节可能丢消息？ACK 失败导致重复投递怎么保证不重复发通知？（`msg_id` + `mq_consume_log` + 业务唯一索引） |
| **Elasticsearch 检索与同步** | MySQL `LIKE` 和 ES 倒排索引差在哪？别名 `tf_articles -> tf_articles_v1` 解决了什么问题？（零停机重建索引） |
| **RAG 权限与 Agent 安全** | 怎么避免用户 A 问出用户 B 的私有 PDF 内容？（向量库 Metadata Filter 强制带 `owner_id`）为什么不能让 LLM 自己传 `userId`？（防止 Prompt Injection 越权） |

> **简历项目描述模板（请仅填入你实际验证过的数据）**：  
> **TechFlow —— AI 智能技术学习平台（独立开发）**  
> 技术栈：Java 21、Spring Boot 3、MySQL 8、Redis 7、RabbitMQ、Elasticsearch 8、Spring AI、Qdrant、Vue 3、Docker  
> - 基于 Spring Security + 双 Token（Access/Refresh）与 Redis 黑名单实现无状态认证与 RBAC 权限控制，通过统一返回体、请求追踪 `requestId`、全局异常处理与 `Idempotency-Key` 规范 API 契约。  
> - 针对热点文章读压力设计 Caffeine + Redis 二级缓存，结合随机 TTL、空值缓存与互斥锁防范雪崩/穿透/击穿，并通过 Redis Pub/Sub 广播多实例本地缓存失效；压测显示热点详情 P99 从 `[XX]ms` 降至 `[XX]ms`，QPS 提升 `[X]` 倍。  
> - 针对限量学习名额高并发抢领场景，采用 Redis Lua 脚本原子扣减库存与去重，配合 RabbitMQ 异步落库及数据库乐观锁/唯一索引实现最终一致性；并通过 Publisher Confirm、手动 ACK、指数退避重试、DLQ 死信队列及 `mq_consume_log` 幂等表保障消息可靠性。  
> - 基于 Elasticsearch（`ik_max_word`）实现高亮全文检索，并支持通过配置降级为 MySQL 搜索；基于 Spring AI + Qdrant 构建支持文档切片与权限隔离（`scope`/`owner_id` Metadata 过滤）的 RAG 知识库，封装 5 个受控平台工具实现基于 SSE 流式输出的 ReAct 学习规划 Agent。
