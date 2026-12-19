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
