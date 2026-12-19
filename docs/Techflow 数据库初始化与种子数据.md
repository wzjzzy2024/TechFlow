# TechFlow —— 数据库初始化与种子数据（MySQL 8.0）

**使用说明**：编码 Agent 可直接将以下两段 SQL 分别拆分为：
- `docker/mysql/01_schema.sql`
- `docker/mysql/02_seed.sql`

> **安全说明**：示例管理员密码哈希为占位符说明，Agent 在初始化或单元测试中务必使用 `BCryptPasswordEncoder` 对环境变量 `INIT_ADMIN_PASSWORD` 动态生成真实哈希（或在 `DataInitializer` 启动器中幂等创建管理员账号），**不要**把明文密码写死在业务代码里。

---

## 一、`docker/mysql/01_schema.sql`（16 张核心表完整 DDL）

```sql
CREATE DATABASE IF NOT EXISTS `techflow`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE `techflow`;

-- 1. 用户表
CREATE TABLE IF NOT EXISTS `sys_user` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户表';

-- 2. 分类表
CREATE TABLE IF NOT EXISTS `category` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(32) NOT NULL COMMENT '分类名称',
  `slug` VARCHAR(32) NOT NULL COMMENT 'URL标识',
  `sort_order` INT NOT NULL DEFAULT 0,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_slug` (`slug`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章分类表';

-- 3. 标签表
CREATE TABLE IF NOT EXISTS `tag` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(32) NOT NULL COMMENT '标签名称',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tag_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章标签表';

-- 4. 文章表
CREATE TABLE IF NOT EXISTS `article` (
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
  KEY `idx_hot_score` (`status`, `hot_score` DESC),
  FULLTEXT KEY `ft_title_summary_content` (`title`, `summary`, `content_md`) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='技术文章表';

-- 5. 文章-标签关联表
CREATE TABLE IF NOT EXISTS `article_tag` (
  `article_id` BIGINT UNSIGNED NOT NULL,
  `tag_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`article_id`, `tag_id`),
  KEY `idx_tag_id` (`tag_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章标签关联表';

-- 6. 评论表（支持二级回复）
CREATE TABLE IF NOT EXISTS `comment` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章评论表';

-- 7. 点赞表（唯一约束防重复）
CREATE TABLE IF NOT EXISTS `article_like` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_user_like` (`article_id`, `user_id`),
  KEY `idx_user_like` (`user_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章点赞表';

-- 8. 收藏表（唯一约束防重复）
CREATE TABLE IF NOT EXISTS `article_favorite` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_user_fav` (`article_id`, `user_id`),
  KEY `idx_user_fav` (`user_id`, `created_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文章收藏表';

-- 9. 用户行为记录表
CREATE TABLE IF NOT EXISTS `user_behavior` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户行为日志表';

-- 10. 站内通知表
CREATE TABLE IF NOT EXISTS `notification` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='站内通知表';

-- 11. 限量名额活动表
CREATE TABLE IF NOT EXISTS `campaign` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='限量名额活动表';

-- 12. 活动领取记录表
CREATE TABLE IF NOT EXISTS `campaign_claim` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `campaign_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `claim_code` VARCHAR(64) NOT NULL COMMENT '发放凭证码',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1成功 2已核销',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_campaign_user` (`campaign_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='活动领取记录表';

-- 13. MQ 消费幂等记录表
CREATE TABLE IF NOT EXISTS `mq_consume_log` (
  `msg_id` VARCHAR(64) NOT NULL COMMENT '消息全局唯一ID',
  `consumer_group` VARCHAR(64) NOT NULL COMMENT '消费者名称',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1已处理 2失败',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`msg_id`, `consumer_group`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='MQ消费幂等表';

-- 14. RAG 知识库文档元数据表
CREATE TABLE IF NOT EXISTS `kb_document` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `owner_id` BIGINT UNSIGNED NOT NULL COMMENT '上传用户ID（0表示平台公共知识库）',
  `scope` VARCHAR(16) NOT NULL DEFAULT 'PRIVATE' COMMENT 'PUBLIC, PRIVATE',
  `file_name` VARCHAR(255) NOT NULL,
  `file_type` VARCHAR(16) NOT NULL COMMENT 'PDF, MD, TXT',
  `file_size` BIGINT UNSIGNED NOT NULL,
  `storage_path` VARCHAR(512) NOT NULL COMMENT '本地或对象存储路径',
  `chunk_count` INT UNSIGNED NOT NULL DEFAULT 0,
  `parse_status` VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING, INDEXING, READY, FAILED',
  `error_msg` VARCHAR(512) DEFAULT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_owner_scope` (`owner_id`, `scope`, `parse_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='RAG知识库文档表';

-- 15. AI 会话表
CREATE TABLE IF NOT EXISTS `ai_session` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(128) NOT NULL DEFAULT '新对话',
  `mode` VARCHAR(16) NOT NULL DEFAULT 'CHAT' COMMENT 'CHAT, RAG, AGENT',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_updated` (`user_id`, `updated_at` DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI会话表';

-- 16. AI 消息记录表
CREATE TABLE IF NOT EXISTS `ai_message` (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI消息记录表';
```

---

## 二、`docker/mysql/02_seed.sql`（幂等种子数据）

```sql
USE `techflow`;

-- 分类（4 个核心分类）
INSERT INTO `category` (`id`, `name`, `slug`, `sort_order`) VALUES
  (1, '后端架构', 'backend', 10),
  (2, '中间件与缓存', 'middleware', 20),
  (3, '数据库原理', 'database', 30),
  (4, 'AI 工程与 RAG', 'ai-engineering', 40)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `sort_order` = VALUES(`sort_order`);

-- 标签（10 个常用技术标签）
INSERT INTO `tag` (`id`, `name`) VALUES
  (1, 'Java'),
  (2, 'Spring Boot'),
  (3, 'Redis'),
  (4, 'Caffeine'),
  (5, 'RabbitMQ'),
  (6, 'Elasticsearch'),
  (7, 'MySQL'),
  (8, '高并发'),
  (9, 'RAG'),
  (10, 'Agent')
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`);

-- 示例演示活动（管理员账号请由 Spring Boot ApplicationRunner 幂等创建并 BCrypt 加密）
INSERT INTO `campaign` (`id`, `title`, `description`, `total_quota`, `remaining_quota`, `start_time`, `end_time`, `version`, `status`) VALUES
  (1, 'Redis 高并发实战资料包限量领取', '每日开放 100 份系统设计与压测源码兑换码，用于验证 Lua 原子扣减与 MQ 异步落库。', 100, 100, NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 30 DAY, 0, 1)
ON DUPLICATE KEY UPDATE `title` = VALUES(`title`);
```

## 三、启动幂等初始化器规范（`DataInitializer.java`）

实现 `ApplicationRunner`：
1. 若 `sys_user` 中不存在 `username = ${INIT_ADMIN_USERNAME:admin}`，则使用 `BCryptPasswordEncoder` 加密 `${INIT_ADMIN_PASSWORD}` 创建 `ROLE_ADMIN` 用户。
2. 若 `article` 表为空，则插入以下 5 篇结构化种子技术文章（`author_id = admin.id`，`status = 1`）：
   - 《Spring Security 与双 Token 无感刷新实战》（分类：后端架构；标签：Java, Spring Boot）
   - 《Redis 缓存穿透、击穿与雪崩完整防护方案》（分类：中间件与缓存；标签：Redis, 高并发）
   - 《Caffeine + Redis 多级缓存与 Pub/Sub 一致性设计》（分类：中间件与缓存；标签：Redis, Caffeine, 高并发）
   - 《RabbitMQ 死信队列、重试与消费幂等落地方案》（分类：中间件与缓存；标签：RabbitMQ, 高并发）
   - 《Spring AI + Qdrant 构建带权限隔离的 RAG 知识库》（分类：AI 工程与 RAG；标签：Spring Boot, RAG, Agent）
3. 插入种子文章后，同步写入 `article_tag` 关联关系，避免首次打开首页空屏。
