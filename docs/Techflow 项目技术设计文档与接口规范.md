# TechFlow —— AI 智能技术学习平台项目技术设计文档与接口规范

**文档版本**：v1.0.0  
**文档定位**：面向单人/小团队从 0 到 1 落地的全栈 + AI 工程蓝图（含架构设计、数据库 DDL、中间件规范、AI/RAG/Agent 设计与完整 RESTful / SSE 接口规范）  
**适用技术栈**：Java 21 + Spring Boot 3.x + MySQL 8.0 + Redis 7.x + RabbitMQ 3.x + Elasticsearch 8.x + Vue 3 + TypeScript + FastAPI (可选独立 AI 服务) / Spring AI + Docker Compose + Nginx

---

## 一、项目概述与范围评估

### 1.1 项目定位

**TechFlow** 是一个面向计算机专业学生与程序员的技术学习与知识管理平台，核心闭环由三条链路组成：

1. **内容与互动链路**：技术文章发布、分类/标签管理、评论、点赞、收藏、全文检索与热度排行。
2. **学习与激励链路**：阅读/收藏/搜索行为埋点、基于标签与热度的文章推荐、限量学习资料/兑换码发放（高并发实验模块）、站内信与系统通知。
3. **AI 智能链路**：流式技术问答（SSE）、个人/平台知识库 RAG 检索增强生成、基于 Function Calling / ReAct 的学习规划 Agent。

### 1.2 对原版方案的工程重构（收敛为 5 个可交付里程碑）

原方案将项目拆分为 V0–V16 共 17 个阶段，且同时包含 Caffeine+Pub/Sub 多级缓存、秒杀会员、MQ 死信队列、ES、LightGBM 机器学习推荐与 ReAct Agent，对单人开发存在明显的**范围蔓延与服务器内存爆炸（OOM）风险**。本规范将其重组为 **5 个可独立部署、随时可用于面试/展示的里程碑**：

| 里程碑 | 对应原版阶段 | 核心新增组件 | 解决的真实工程问题 | 验收标准 |
| :--- | :--- | :--- | :--- | :--- |
| **M1：核心 Web 与权限闭环** | V0 + V1 | Spring Boot、MySQL、MyBatis-Plus、Spring Security、JWT、Vue 3 | 跑通用户认证、RBAC 权限控制与基础 CRUD | 可独立注册登录、发文章、点赞收藏评论、后台管理 |
| **M2：缓存与并发控制** | V2 + V3 + V4 | Redis（Cache-Aside、ZSet、Lua）、Caffeine（可选 L1） | 缓解热点文章读压力；防止重复点赞与限量名额超发 | 压测热点查询 P99 显著下降；并发抢名额无超发/重复 |
| **M3：异步解耦与全文检索** | V5 + V6 | RabbitMQ（Retry + DLQ + 幂等）、Elasticsearch 8（或 MySQL 全文索引兜底） | 发布文章时剥离非核心耗时操作；替代 `LIKE '%kw%'` | 文章发布接口仅写库+投递 MQ；支持分词高亮搜索 |
| **M4：AI 问答、RAG 与 Agent** | V10–V13 | LLM API、Embedding、Qdrant/pgvector/ES Vector、SSE 流式输出、Tool Calling | 让 AI 回答结合平台与用户私有资料，并能调用平台工具 | 支持引用溯源的 RAG 问答与至少 4 个平台工具的 Agent |
| **M5：工程化、部署与压测** | V7–V8 + V14–V16 | 行为埋点、基础推荐、Docker Compose、Nginx、HTTPS、JMeter | 具备公网可访问、可观测、可复现的压测数据 | 一键 Compose 启动；输出完整 README、架构图与压测报告 |

> **剪裁建议**：原版 **V9（TF-IDF / Random Forest / LightGBM）** 属于可选加分项，在已引入 Embedding 向量检索的项目中性价比偏低，建议移至 Backlog；**多实例 Caffeine + Redis Pub/Sub** 在单机部署时无实际收益，建议在 M2 先完成 Redis 单级缓存，多实例实验放在 Docker Compose 横向扩容时再验证。

### 1.3 云服务器资源规划（避免 OOM）

| 环境 | 推荐配置 | 组件部署策略 |
| :--- | :--- | :--- |
| **本地开发机** | 16GB+ RAM | MySQL、Redis、RabbitMQ、ES/向量库通过 Docker Compose 启动，前后端宿主机热重载 |
| **低配云服务器（2C2G / 2C4G）** | 2 vCPU / 4GB RAM | 仅跑 Nginx + Spring Boot + MySQL + Redis + 轻量向量库（或复用 SQLite/Qdrant 限内存），**关闭或使用云托管 ES** |
| **标准演示服务器（4C8G）** | 4 vCPU / 8GB RAM | 全栈 Docker Compose 部署，ES JVM 堆内存限制 `-Xms1g -Xmx1g`，AI 推理调用外部 LLM API（不本地跑大模型） |

---

## 二、总体系统架构

### 2.1 分层架构与组件职责

```mermaid
flowchart TB
    Client["浏览器 / Vue 3 前端"] --> Nginx["Nginx (反向代理 / HTTPS / 静态资源 / SSE 关闭缓冲)"]
    Nginx --> API["Spring Boot 后端 (REST API / Security / 业务逻辑)"]
    Nginx --> AISvc["AI Service (FastAPI 或 Spring AI 模块)"]

    API --> L1["Caffeine 本地缓存 (可选 L1)"]
    L1 --> Redis["Redis 7 (L2 缓存 / ZSet 热榜 / Lua 原子扣减 / 幂等 / PubSub)"]
    Redis --> MySQL["MySQL 8 (核心事务数据)"]

    API --> MQ["RabbitMQ (Topic Exchange / Retry / DLQ)"]
    MQ --> SearchWorker["搜索同步消费者"]
    MQ --> NotifyWorker["通知与站内信消费者"]
    MQ --> RecWorker["行为聚合与推荐计算消费者"]

    SearchWorker --> ES["Elasticsearch 8 (全文检索 / 高亮 / 向量检索可选)"]
    NotifyWorker --> MySQL
    RecWorker --> Redis

    API --> AISvc
    AISvc --> VectorDB["向量存储 (Qdrant 或 ES dense_vector)"]
    AISvc --> LLM["外部 LLM & Embedding API"]
    AISvc -. "Function Calling 回调内部受控接口" .-> API
```

### 2.2 AI 模块实现路线选择（二选一）

1. **路线 A（推荐 Java 后端主导）：Spring Boot + Spring AI**  
   优点：无需维护两套语言环境，Tool Calling 可直接调用本地 Service Bean，减少跨服务鉴权与 Docker 内存开销。
2. **路线 B（推荐 AI 工程化展示）：Spring Boot + Python FastAPI (`ai-service`)**  
   优点：PDF/Markdown 文档解析、切分（LangChain / LlamaIndex）、Rerank 生态更成熟。  
   注意：两个服务之间需通过 **内部 Shared Token（`X-Internal-Token`）** 或 mTLS 鉴权，并严格限制 Agent 可回调的只读/受控接口白名单。

### 2.3 推荐仓库目录结构

```text
TechFlow/
├── backend/                     # Spring Boot 3 多模块或单模块工程
│   ├── src/main/java/com/techflow/
│   │   ├── common/              # 统一返回 Result、异常码、全局异常、常量
│   │   ├── config/              # Security、Redis、RabbitMQ、ES、OpenAPI 配置
│   │   ├── module/
│   │   │   ├── auth/            # 登录、注册、JWT 刷新、登出
│   │   │   ├── user/            # 用户资料、RBAC 角色
│   │   │   ├── article/         # 文章、分类、标签 CRUD 与热度
│   │   │   ├── interaction/     # 点赞、收藏、评论
│   │   │   ├── search/          # ES 搜索与同步逻辑
│   │   │   ├── campaign/        # 限量学习名额/兑换码活动（Lua + MQ）
│   │   │   ├── behavior/        # 用户行为埋点与基础推荐
│   │   │   ├── notification/    # 站内信与系统通知
│   │   │   └── ai/              # AI 会话、知识库元数据、Agent 工具回调
│   │   └── TechFlowApplication.java
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── lua/                 # Redis Lua 脚本（claim_quota.lua 等）
│   └── pom.xml
├── ai-service/                  # 可选 Python FastAPI RAG/Agent 微服务
├── frontend/                    # Vue 3 + Vite + TypeScript + Pinia + Element Plus
├── docker/
│   ├── nginx/nginx.conf
│   ├── mysql/init.sql
│   └── docker-compose.yml
├── docs/
│   ├── api-spec.md              # 接口规范（本文档核心部分）
│   ├── architecture.md
│   └── benchmark-report.md      # JMeter 压测前后对比
└── README.md
```

---

## 三、数据库设计（MySQL 8.0 DDL）

### 3.1 设计规范

- 所有表统一使用 `InnoDB` 引擎、`utf8mb4` 字符集、`utf8mb4_0900_ai_ci` 排序规则。
- 主键统一使用 `BIGINT UNSIGNED`（可自增或雪花 ID，单机阶段推荐自增便于排查）。
- 必须包含 `created_at` 与 `updated_at`，核心业务表支持逻辑删除 `deleted`（`0` 未删除 / `1` 已删除）。
- 防止重复点赞、重复收藏、重复抢名额、重复消费 MQ 消息，**一律在数据库层加唯一索引兜底**。

### 3.2 核心表结构

```sql
-- 1. 用户表
CREATE TABLE `sys_user` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` VARCHAR(32) NOT NULL COMMENT '登录用户名（唯一）',
  `email` VARCHAR(128) NOT NULL COMMENT '邮箱（唯一）',
  `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt 加密密码',
  `nickname` VARCHAR(64) NOT NULL COMMENT '昵称',
  `avatar_url` VARCHAR(255) DEFAULT NULL COMMENT '头像URL',
  `bio` VARCHAR(255) DEFAULT NULL COMMENT '个人简介',
  `role` VARCHAR(20) NOT NULL DEFAULT 'USER' COMMENT '角色: USER, ADMIN',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态: 1正常 0禁用',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  UNIQUE KEY `uk_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 2. 分类表
CREATE TABLE `category` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(32) NOT NULL COMMENT '分类名称',
  `slug` VARCHAR(32) NOT NULL COMMENT 'URL标识',
  `sort_order` INT NOT NULL DEFAULT 0,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_slug` (`slug`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章分类表';

-- 3. 标签表
CREATE TABLE `tag` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(32) NOT NULL COMMENT '标签名称',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tag_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章标签表';

-- 4. 文章表
CREATE TABLE `article` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `author_id` BIGINT UNSIGNED NOT NULL COMMENT '作者用户ID',
  `category_id` BIGINT UNSIGNED NOT NULL COMMENT '分类ID',
  `title` VARCHAR(128) NOT NULL COMMENT '标题',
  `summary` VARCHAR(512) NOT NULL DEFAULT '' COMMENT '摘要',
  `content_md` LONGTEXT NOT NULL COMMENT 'Markdown 正文',
  `cover_url` VARCHAR(255) DEFAULT NULL COMMENT '封面图',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态: 0草稿 1已发布 2已下架',
  `view_count` BIGINT UNSIGNED NOT NULL DEFAULT 0,
  `like_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `favorite_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `comment_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `hot_score` DOUBLE NOT NULL DEFAULT 0 COMMENT '综合热度分',
  `version` INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  `published_at` DATETIME DEFAULT NULL COMMENT '发布时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_category_status_pub` (`category_id`, `status`, `published_at` DESC),
  KEY `idx_author_status` (`author_id`, `status`),
  KEY `idx_hot_score` (`status`, `hot_score` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技术文章表';

-- 5. 文章-标签关联表
CREATE TABLE `article_tag` (
  `article_id` BIGINT UNSIGNED NOT NULL,
  `tag_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`article_id`, `tag_id`),
  KEY `idx_tag_id` (`tag_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章标签关联表';

-- 6. 评论表（支持二级回复）
CREATE TABLE `comment` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `parent_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '根评论ID，0表示一级评论',
  `reply_to_user_id` BIGINT UNSIGNED DEFAULT NULL COMMENT '被回复用户ID',
  `content` VARCHAR(1024) NOT NULL,
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1正常 0隐藏',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `deleted` TINYINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_article_parent_created` (`article_id`, `parent_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章评论表';

-- 7. 点赞表（唯一约束防重复）
CREATE TABLE `article_like` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_user_like` (`article_id`, `user_id`),
  KEY `idx_user_like` (`user_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章点赞表';

-- 8. 收藏表（唯一约束防重复）
CREATE TABLE `article_favorite` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_user_fav` (`article_id`, `user_id`),
  KEY `idx_user_fav` (`user_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章收藏表';

-- 9. 用户行为记录表（推荐与 AI 学习计划依据）
CREATE TABLE `user_behavior` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `article_id` BIGINT UNSIGNED DEFAULT NULL,
  `action_type` VARCHAR(20) NOT NULL COMMENT 'VIEW, LIKE, FAVORITE, COMMENT, SEARCH, STUDY',
  `keyword` VARCHAR(128) DEFAULT NULL COMMENT 'SEARCH 时的关键词',
  `duration_sec` INT UNSIGNED DEFAULT 0 COMMENT '阅读/学习时长(秒)',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_created` (`user_id`, `created_at` DESC),
  KEY `idx_action_article` (`action_type`, `article_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户行为日志表';

-- 10. 站内通知表
CREATE TABLE `notification` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL COMMENT '接收用户ID',
  `type` VARCHAR(24) NOT NULL COMMENT 'SYSTEM, COMMENT, LIKE, FAVORITE, CAMPAIGN',
  `title` VARCHAR(128) NOT NULL,
  `content` VARCHAR(512) NOT NULL,
  `ref_id` BIGINT UNSIGNED DEFAULT NULL COMMENT '关联业务ID',
  `is_read` TINYINT NOT NULL DEFAULT 0 COMMENT '0未读 1已读',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_read_created` (`user_id`, `is_read`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内通知表';

-- 11. 限量活动表（替代生硬“每天抢免费会员”，支持课程名额/兑换码/资料包）
CREATE TABLE `campaign` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `title` VARCHAR(128) NOT NULL,
  `description` VARCHAR(512) DEFAULT '',
  `total_quota` INT NOT NULL,
  `remaining_quota` INT NOT NULL,
  `start_time` DATETIME NOT NULL,
  `end_time` DATETIME NOT NULL,
  `version` INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '0未开始 1进行中 2已结束',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='限量名额活动表';

-- 12. 活动领取记录表（防一人多领）
CREATE TABLE `campaign_claim` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `campaign_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `claim_code` VARCHAR(64) NOT NULL COMMENT '发放凭证码',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1成功 2已核销',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_campaign_user` (`campaign_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='活动领取记录表';

-- 13. MQ 消费幂等记录表
CREATE TABLE `mq_consume_log` (
  `msg_id` VARCHAR(64) NOT NULL COMMENT '消息全局唯一ID',
  `consumer_group` VARCHAR(64) NOT NULL COMMENT '消费者名称',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1已处理 2失败',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`msg_id`, `consumer_group`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='MQ消费幂等表';

-- 14. 知识库文档元数据表
CREATE TABLE `kb_document` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `owner_id` BIGINT UNSIGNED NOT NULL COMMENT '上传用户ID（0表示平台公共知识库）',
  `scope` VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT 'PUBLIC, PRIVATE',
  `file_name` VARCHAR(255) NOT NULL,
  `file_type` VARCHAR(16) NOT NULL COMMENT 'PDF, MD, TXT',
  `file_size` BIGINT UNSIGNED NOT NULL,
  `storage_path` VARCHAR(512) NOT NULL COMMENT '对象存储或本地路径',
  `chunk_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `parse_status` VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING, INDEXING, READY, FAILED',
  `error_msg` VARCHAR(512) DEFAULT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_owner_scope` (`owner_id`, `scope`, `parse_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG知识库文档表';

-- 15. AI 对话会话表
CREATE TABLE `ai_session` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(128) NOT NULL DEFAULT '新对话',
  `mode` VARCHAR(16) NOT NULL DEFAULT 'CHAT' COMMENT 'CHAT, RAG, AGENT',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_updated` (`user_id`, `updated_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI会话表';

-- 16. AI 消息记录表
CREATE TABLE `ai_message` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `session_id` BIGINT UNSIGNED NOT NULL,
  `role` VARCHAR(16) NOT NULL COMMENT 'user, assistant, tool',
  `content` LONGTEXT NOT NULL,
  `citations_json` JSON DEFAULT NULL COMMENT 'RAG引用片段元数据数组',
  `tool_calls_json` JSON DEFAULT NULL COMMENT 'Agent调用工具记录',
  `token_usage` INT UNSIGNED DEFAULT 0,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_session_created` (`session_id`, `created_at` ASC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI消息记录表';
```

---

## 四、中间件设计与一致性方案

### 4.1 Redis Key 设计与策略规范

| Key 模板 | 数据结构 | TTL | 用途与异常防护说明 |
| :--- | :--- | :--- | :--- |
| `tf:auth:refresh:{userId}` | String | 7d | 存储当前有效的 Refresh Token 哈希，支持主动登出与踢下线 |
| `tf:auth:blacklist:{jti}` | String | 剩余有效期 | Access Token 登出黑名单 |
| `tf:article:detail:{id}` | String (JSON) | `30m + rand(0, 5m)` | Cache-Aside 缓存文章详情；随机 TTL 防雪崩；空值存 `__NULL__` (TTL 2m) 防穿透 |
| `tf:lock:article:{id}` | String | 10s | 缓存击穿互斥锁（`SET NX PX`） |
| `tf:article:hot:daily` | ZSet | 48h | 按日文章热度榜，`member=articleId, score=加权热度` |
| `tf:article:uv:{id}:{date}` | HyperLogLog | 7d | 近似去重统计文章日 UV |
| `tf:campaign:stock:{id}` | String | 活动结束+1h | 活动剩余库存（预热写入，Lua 原子扣减） |
| `tf:campaign:users:{id}` | Set | 活动结束+1h | 已领取用户集合（防一人多领） |
| `tf:idem:{userId}:{biz}:{token}` | String | 10m | 关键写接口幂等 Token |
| `tf:ratelimit:{scope}:{id}` | String / ZSet | 1s–60s | 滑动窗口限流（登录、抢名额、AI 对话） |
| `tf:channel:cache:evict` | Pub/Sub | N/A | 多实例部署时广播 `articleId` 以淘汰本地 Caffeine 缓存 |

#### 限量名额原子扣减 Lua 脚本（`claim_quota.lua`）

```lua
-- KEYS[1]: tf:campaign:stock:{campaignId}
-- KEYS[2]: tf:campaign:users:{campaignId}
-- ARGV[1]: userId
-- 返回值: 1=成功, 0=库存不足, -1=已领取

if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return -1
end
local stock = tonumber(redis.call('GET', KEYS[1]) or '0')
if stock <= 0 then
    return 0
end
redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return 1
```

> **最终一致性**：Lua 返回 `1` 后立即发送 RabbitMQ 异步消息落库 `campaign_claim` 并执行 `UPDATE campaign SET remaining_quota = remaining_quota - 1, version = version + 1 WHERE id = ? AND remaining_quota > 0`；若 MQ 落库最终失败进入 DLQ，人工/补偿任务回滚 Redis 库存并移除用户集合。

### 4.2 RabbitMQ 拓扑与可靠性设计

| 组件 | 名称 | 类型 / 属性 | 路由键 / 说明 |
| :--- | :--- | :--- | :--- |
| Business Exchange | `tf.article.exchange` | Topic (Durable) | 文章生命周期事件 |
| Business Exchange | `tf.campaign.exchange` | Direct (Durable) | 限量名额异步落库 |
| Dead Letter Exchange | `tf.dlx.exchange` | Direct (Durable) | 统一死信交换机 |
| Queue (ES 同步) | `tf.queue.article.es` | Durable + DLX | 绑定 `article.*` |
| Queue (站内通知) | `tf.queue.notify` | Durable + DLX | 绑定 `article.published`、`interaction.*` |
| Queue (推荐/热度) | `tf.queue.rec` | Durable + DLX | 绑定 `article.*`、`behavior.*` |
| Queue (活动落库) | `tf.queue.campaign.claim` | Durable + DLX | 绑定 `campaign.claim` |
| Queue (死信队列) | `tf.queue.dlq` | Durable | 绑定 `dlq.#`，告警并人工/脚本重放 |

**可靠性三道防线**：
1. **生产端**：开启 Publisher Confirms + Returns；消息持久化（`deliveryMode=2`）且附带全局唯一 `msgId`（UUID）。
2. **消费端**：开启手动 `ACK`；业务处理前先查/插 `mq_consume_log(msg_id, consumer_group)` 实现幂等；异常时指数退避重试 3 次（`1s -> 5s -> 15s`），仍失败则 `basicNack(requeue=false)` 进入 DLQ。
3. **兜底对账**：定时任务（每 5 分钟）扫描最近 1 小时 `article.updated_at` 对比 ES 版本，防止极端丢消息导致搜索索引漂移。

### 4.3 Elasticsearch 8.x 索引设计（`tf_articles_v1`）

使用别名 `tf_articles` 指向 `tf_articles_v1`，便于后续零停机重建索引：

```json
{
  "mappings": {
    "properties": {
      "id": { "type": "long" },
      "title": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart",
        "boost": 3.0
      },
      "summary": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart"
      },
      "content": {
        "type": "text",
        "analyzer": "ik_max_word",
        "search_analyzer": "ik_smart"
      },
      "categoryId": { "type": "long" },
      "categoryName": { "type": "keyword" },
      "tags": { "type": "keyword" },
      "authorName": { "type": "keyword" },
      "hotScore": { "type": "double" },
      "publishedAt": { "type": "date" }
    }
  }
}
```

---

## 五、AI / RAG / Agent 核心设计

### 5.1 RAG 文档入库与检索流程

1. **文档解析**：支持 PDF、Markdown、TXT；剔除页眉页脚与无效空行。
2. **智能切分（Chunking）**：按 Markdown 标题层级 + 固定窗口切分，`chunk_size = 500~800 tokens`，`overlap = 100 tokens`，保留元数据 `document_id`、`owner_id`、`scope`、`title`、`section`。
3. **向量化与写入**：调用 Embedding 模型写入 Qdrant（或 ES `dense_vector`），并在 `kb_document` 更新状态为 `READY`。
4. **混合检索与权限过滤**：查询时必须强制附加权限过滤条件：`scope == 'PUBLIC' OR owner_id == currentUserId`，防止越权泄露其他用户私有资料；取 Top-K=5 片段拼接为带编号上下文 `[1]...[5]` 输入 LLM，要求回答内联标注引用来源。

### 5.2 Agent 工具清单（Function Calling JSON Schema 摘要）

| 工具名 | 参数 | 权限范围 | 作用 |
| :--- | :--- | :--- | :--- |
| `search_articles` | `{ query: string, categoryId?: number, topK?: number }` | 公开已发布文章 | 调用 ES 搜索技术文章 |
| `get_article_detail` | `{ articleId: number }` | 公开已发布文章 | 读取文章摘要与关键段落 |
| `search_knowledge_base` | `{ query: string, scope?: "ALL"|"PUBLIC"|"PRIVATE", topK?: number }` | 当前用户可见知识库 | 向量检索 RAG 文档片段 |
| `get_user_learning_history` | `{ days?: number, limit?: number }` | **仅当前登录用户** | 查询近期浏览、收藏、搜索记录 |
| `recommend_articles` | `{ topic?: string, limit?: number }` | 当前用户兴趣画像 | 返回个性化推荐文章列表 |

**Agent 安全护栏**：
- 单个请求最大工具调用轮次（`max_steps`）限制为 `4` 轮，防止死循环烧 Token。
- `userId` 必须由后端从 JWT 上下文注入，**绝不允许 LLM 作为参数自行传入**，避免越权读取他人学习记录。

---

## 六、技术接口规范（RESTful + SSE API Specification）

### 6.1 通用约定

- **Base URL**：`/api/v1`（HTTPS 生产环境 `https://your-domain.com/api/v1`）
- **数据格式**：请求与响应统一 `application/json; charset=UTF-8`（文件上传使用 `multipart/form-data`，AI 流式对话使用 `text/event-stream`）。
- **认证方式**：除公开接口外，请求头携带：
  ```http
  Authorization: Bearer <access_token>
  ```
- **请求追踪与幂等**：
  - `X-Request-Id`：客户端可选传入，服务端响应头原样回传并写入日志 MDC。
  - `Idempotency-Key`：关键写操作（创建活动领取、发布文章等）可选传入，防重复提交。
- **时间格式**：ISO-8601 UTC 字符串，如 `"2026-12-19T12:30:00Z"`。
- **分页规范**：常规分页使用 `page`（从 1 开始）和 `pageSize`（默认 10，最大 50）；高频信息流/消息列表支持游标分页 `cursor` + `limit`。

### 6.2 统一响应体与全局错误码

#### 统一成功/失败 JSON 结构

```json
{
  "code": 0,
  "message": "ok",
  "data": {},
  "requestId": "req_9f2a4c1e8b3d",
  "timestamp": 1797654400000
}
```

#### 分页数据结构（置于 `data` 内）

```json
{
  "items": [],
  "page": 1,
  "pageSize": 10,
  "total": 128,
  "hasMore": true
}
```

#### 错误码字典

| HTTP 状态码 | 业务 `code` | 含义 | 处理建议 |
| :--- | :--- | :--- | :--- |
| 200 | `0` | 成功 | 正常处理 `data` |
| 400 | `40001` | 参数校验失败 | 提示具体校验字段 |
| 400 | `40002` | 文件类型/大小不支持 | 限制为 PDF/MD/TXT 且 ≤ 20MB |
| 401 | `40101` | 未登录或 Access Token 缺失/过期 | 前端尝试调用 `/auth/refresh` 续期 |
| 401 | `40102` | Refresh Token 无效或已失效 | 跳转登录页 |
| 403 | `40301` | 无操作权限（非作者/非管理员） | 提示权限不足 |
| 404 | `40401` | 资源不存在（文章/用户/文档等） | 提示内容已删除或不存在 |
| 409 | `40901` | 用户名或邮箱已存在 | 提示更换 |
| 409 | `40902` | 重复操作（已领取名额/幂等拦截） | 返回已有状态 |
| 409 | `40903` | 限量名额已抢光 | 提示活动已结束或库存不足 |
| 429 | `42901` | 触发接口限流 | 前端退避重试 |
| 500 | `50001` | 服务端内部错误 | 保留 `requestId` 供排查 |
| 503 | `50301` | 下游 AI / 搜索服务暂时不可用 | 降级提示稍后重试 |

---

### 6.3 认证与用户模块（`/auth`, `/users`）

#### 1. 用户注册
- `POST /api/v1/auth/register`（公开）
- Request:
  ```json
  {
    "username": "techlearner",
    "email": "learner@example.com",
    "password": "StrongPassword123!",
    "nickname": "小王学后端"
  }
  ```
- Response `data`:
  ```json
  {
    "userId": 1001,
    "username": "techlearner",
    "nickname": "小王学后端",
    "role": "USER"
  }
  ```

#### 2. 用户登录
- `POST /api/v1/auth/login`（公开，限流：IP 20次/分钟）
- Request:
  ```json
  {
    "account": "techlearner",
    "password": "StrongPassword123!"
  }
  ```
- Response `data`:
  ```json
  {
    "accessToken": "eyJhbGciOi...",
    "refreshToken": "eyJhbGciOi...",
    "expiresIn": 7200,
    "user": {
      "id": 1001,
      "username": "techlearner",
      "nickname": "小王学后端",
      "avatarUrl": null,
      "role": "USER"
    }
  }
  ```

#### 3. 刷新 Token
- `POST /api/v1/auth/refresh`（公开）
- Request: `{ "refreshToken": "eyJhbGciOi..." }`
- Response `data`: 同登录响应中的 `accessToken`、`refreshToken`、`expiresIn`。

#### 4. 退出登录
- `POST /api/v1/auth/logout`（需登录）
- 逻辑：将当前 Access Token `jti` 写入 Redis 黑名单，并删除 `tf:auth:refresh:{userId}`。

#### 5. 获取/更新当前用户资料
- `GET /api/v1/users/me`（需登录）
- `PUT /api/v1/users/me`（需登录）
- Request (`PUT`): `{ "nickname": "新昵称", "avatarUrl": "https://...", "bio": "专注 Java 与 AI" }`

---

### 6.4 文章、分类与互动模块（`/articles`, `/categories`, `/comments`）

| 方法 | 路径 | 权限 | 说明 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/categories` | 公开 | 获取全部分类及文章数 |
| `GET` | `/api/v1/articles` | 公开 | 分页查询已发布文章（Query: `page`, `pageSize`, `categoryId`, `tag`, `sort=latest|hot`） |
| `GET` | `/api/v1/articles/hot` | 公开 | 获取 Redis ZSet 热门文章 Top N（Query: `limit=10`） |
| `GET` | `/api/v1/articles/{id}` | 公开 | 文章详情（走 Caffeine/Redis 多级缓存，异步记录浏览与 UV） |
| `POST` | `/api/v1/articles` | 登录 | 发布/存草稿（发布后投递 MQ 同步 ES、通知、推荐） |
| `PUT` | `/api/v1/articles/{id}` | 作者/管理员 | 编辑文章（更新 DB -> 删除 Redis -> 广播失效 -> 投递 MQ） |
| `DELETE` | `/api/v1/articles/{id}` | 作者/管理员 | 逻辑删除文章（同步删缓存、投递 MQ 删除 ES） |
| `POST` | `/api/v1/articles/{id}/like` | 登录 | 点赞（幂等，唯一索引防重） |
| `DELETE` | `/api/v1/articles/{id}/like` | 登录 | 取消点赞 |
| `POST` | `/api/v1/articles/{id}/favorite` | 登录 | 收藏（幂等） |
| `DELETE` | `/api/v1/articles/{id}/favorite` | 登录 | 取消收藏 |
| `GET` | `/api/v1/articles/{id}/comments` | 公开 | 分页获取评论列表（含子回复） |
| `POST` | `/api/v1/articles/{id}/comments` | 登录 | 发表评论或回复 |
| `DELETE` | `/api/v1/comments/{commentId}` | 作者/管理员 | 删除评论 |

#### 发布文章示例（`POST /api/v1/articles`）
- Request:
  ```json
  {
    "title": "Redis 缓存击穿与逻辑过期实战",
    "categoryId": 2,
    "tags": ["Redis", "高并发", "缓存"],
    "summary": "对比互斥锁与逻辑过期两种防击穿方案的适用场景。",
    "contentMd": "# 背景\n...",
    "coverUrl": null,
    "status": 1
  }
  ```
- Response `data`: `{ "id": 2048, "status": 1, "publishedAt": "2026-12-19T12:30:00Z" }`

#### 发表评论示例（`POST /api/v1/articles/{id}/comments`）
- Request: `{ "content": "讲解非常清晰！", "parentId": 0, "replyToUserId": null }`
- Response `data`: `{ "id": 5012, "articleId": 2048, "parentId": 0, "createdAt": "2026-12-19T12:35:00Z" }`

---

### 6.5 搜索、行为与推荐模块（`/search`, `/behaviors`, `/recommendations`）

#### 1. 全文检索文章
- `GET /api/v1/search/articles`（公开）
- Query 参数：`q`（必填）、`categoryId`、`tag`、`sort=relevance|latest|hot`、`page=1`、`pageSize=10`
- Response `data`:
  ```json
  {
    "items": [
      {
        "id": 2048,
        "title": "Redis 缓存击穿与逻辑过期实战",
        "titleHighlight": "<em>Redis</em> 缓存击穿与逻辑过期实战",
        "summaryHighlight": "对比互斥锁与逻辑过期两种<em>缓存</em>方案...",
        "categoryName": "中间件",
        "tags": ["Redis", "高并发"],
        "hotScore": 92.4,
        "publishedAt": "2026-12-19T12:30:00Z"
      }
    ],
    "total": 14,
    "page": 1,
    "pageSize": 10,
    "engine": "elasticsearch"
  }
  ```

#### 2. 上报学习/阅读行为
- `POST /api/v1/behaviors`（需登录）
- Request: `{ "articleId": 2048, "actionType": "STUDY", "durationSec": 300 }`

#### 3. 获取推荐文章
- `GET /api/v1/recommendations/articles`（可选登录；未登录降级为热门榜）
- Query 参数：`limit=10`
- 推荐计分参考公式：`Score = 0.5 * 标签兴趣匹配分 + 0.3 * 归一化热度分 + 0.2 * 新鲜度衰减分`。

---

### 6.6 限量名额活动模块（高并发模块 `/campaigns`）

| 方法 | 路径 | 权限 | 说明 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/campaigns` | 公开 | 获取活动列表与当前状态 |
| `GET` | `/api/v1/campaigns/{id}` | 公开 | 获取活动详情与缓存余量 |
| `POST` | `/api/v1/campaigns/{id}/claim` | 登录（强限流） | 抢领名额/兑换码（Redis Lua 原子扣减 -> MQ 异步落库） |
| `GET` | `/api/v1/campaigns/my-claims` | 登录 | 查看我的领取记录与凭证码 |

#### 抢领名额响应示例（`POST /api/v1/campaigns/{id}/claim`）
- 成功（已入队异步落库）：
  ```json
  {
    "code": 0,
    "message": "ok",
    "data": {
      "campaignId": 1,
      "claimStatus": "PROCESSING",
      "tip": "名额已锁定，凭证码将在数秒内发放至您的领取记录与站内信"
    }
  }
  ```
- 重复领取返回 HTTP `409` / `code: 40902`；已抢光返回 HTTP `409` / `code: 40903`。

---

### 6.7 站内通知模块（`/notifications`）

| 方法 | 路径 | 权限 | 说明 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/notifications` | 登录 | 分页查询通知（Query: `isRead=0|1`, `page`, `pageSize`） |
| `GET` | `/api/v1/notifications/unread-count` | 登录 | 获取未读数 `{ "unreadCount": 5 }` |
| `PUT` | `/api/v1/notifications/{id}/read` | 登录 | 标记单条已读 |
| `PUT` | `/api/v1/notifications/read-all` | 登录 | 全部标记已读 |

---

### 6.8 知识库（RAG）与 AI / Agent 模块（`/kb`, `/ai`）

#### 1. 上传知识库文档
- `POST /api/v1/kb/documents`（需登录，`multipart/form-data`）
- Form 字段：`file`（PDF/MD/TXT，≤20MB）、`scope`（`PRIVATE`，管理员可选 `PUBLIC`）
- Response `data`:
  ```json
  {
    "documentId": 301,
    "fileName": "Redis设计与实现笔记.pdf",
    "parseStatus": "PENDING"
  }
  ```

#### 2. 查询/删除知识库文档
- `GET /api/v1/kb/documents`（需登录，Query: `scope=ALL|PUBLIC|PRIVATE`, `page`, `pageSize`）
- `DELETE /api/v1/kb/documents/{id}`（需登录，同时删除向量库对应 chunks）

#### 3. AI 会话管理
- `POST /api/v1/ai/sessions`（需登录）— Request: `{ "mode": "AGENT", "title": "Redis学习规划" }`
- `GET /api/v1/ai/sessions`（需登录）— 获取当前用户会话列表
- `GET /api/v1/ai/sessions/{sessionId}/messages`（需登录）— 获取历史消息

#### 4. AI 流式对话（统一支持 Chat / RAG / Agent）
- `POST /api/v1/ai/chat/stream`（需登录，限流：用户 10 次/分钟）
- Content-Type 响应：`text/event-stream; charset=utf-8`（Nginx 需配置 `proxy_buffering off;`）
- Request:
  ```json
  {
    "sessionId": 88,
    "mode": "AGENT",
    "message": "根据我最近的学习记录，帮我找 3 篇 Redis 缓存文章并制定 3 天学习计划",
    "documentIds": []
  }
  ```
- SSE 事件协议（按顺序推送）：
  ```text
  event: meta
  data: {"messageId": 1024, "mode": "AGENT"}

  event: tool_start
  data: {"tool": "get_user_learning_history", "args": {"days": 14, "limit": 20}}

  event: tool_result
  data: {"tool": "get_user_learning_history", "summary": "共查询到 12 条近期学习记录"}

  event: citation
  data: {"index": 1, "sourceType": "ARTICLE", "id": 2048, "title": "Redis 缓存击穿与逻辑过期实战", "snippet": "逻辑过期不设置物理TTL..."}

  event: delta
  data: {"content": "根据你最近的学习记录，"}

  event: delta
  data: {"content": "建议按以下 3 天顺序深入 Redis 缓存..."}

  event: done
  data: {"tokenUsage": 1240, "finishReason": "stop"}
  ```
- 异常时推送 `event: error`，如：`data: {"code": 50301, "message": "模型服务响应超时，请重试"}`。

---

### 6.9 管理后台模块（`/admin`，仅 `ROLE_ADMIN`）

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| `GET` | `/api/v1/admin/users` | 分页查询用户列表 |
| `PUT` | `/api/v1/admin/users/{id}/status` | 启用/禁用用户 |
| `POST` | `/api/v1/admin/categories` | 新增分类 |
| `PUT` | `/api/v1/admin/categories/{id}` | 修改分类 |
| `POST` | `/api/v1/admin/campaigns` | 创建限量名额活动并预热库存至 Redis |
| `GET` | `/api/v1/admin/metrics/overview` | 看板指标（用户数、文章数、今日调用、DLQ 堆积数） |

---

## 七、部署、安全与压测验收标准

### 7.1 Nginx 关键配置片段（含 SSE 防缓冲）

```nginx
server {
    listen 80;
    server_name your-domain.com;

    location / {
        root /usr/share/nginx/html;
        try_files $uri $uri/ /index.html;
    }

    location /api/v1/ai/chat/stream {
        proxy_pass http://backend:8080;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 120s;
    }

    location /api/ {
        proxy_pass http://backend:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}
```

### 7.2 最低安全与工程化清单

- [ ] 密码使用 `BCryptPasswordEncoder` 存储，绝不返回 `password_hash`。
- [ ] 所有 SQL 使用 MyBatis-Plus 参数绑定，严禁字符串拼接 `${}`。
- [ ] 敏感配置（JWT Secret、DB 密码、LLM API Key）一律通过环境变量注入，严禁提交到 Git。
- [ ] 上传文件校验扩展名 + MIME + 大小，重命名保存防止路径穿越。
- [ ] 对用户评论与 Markdown 渲染执行 XSS 过滤（前端 DOMPurify + 后端白名单）。
- [ ] 接口文档使用 `springdoc-openapi` 自动生成 Swagger UI（生产环境可关闭或加鉴权）。

### 7.3 JMeter 压测对比模板（填入真实测量值后放入 README）

| 测试场景 | 并发线程数 | 压测条件 | 平均响应 (ms) | P95 (ms) | P99 (ms) | QPS | 错误率 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 文章详情（无缓存） | `[待填]` | 纯查 MySQL | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 文章详情（Redis） | `[待填]` | Cache-Aside | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 限量名额抢领 | `[待填]` | Lua + MQ | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 全文检索 | `[待填]` | ES `ik_smart` | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
