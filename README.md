# TechFlow · v0.4.0

TechFlow 提供技术文章、Markdown 编辑、互动、双 Token 登录、管理员接口、多级缓存、今日热榜、日 UV、滑动窗口限流和限量活动。M3 加入 RabbitMQ 异步处理、站内通知、MySQL 搜索与可选的 Elasticsearch 中文检索。

## 本地运行

使用 Temurin 21、Maven 3.9.x、MySQL 8.0、Redis 7.2 Alpine、RabbitMQ 3.13 Management Alpine、Node.js 20+ 和 npm。以下命令从仓库根目录使用 PowerShell 7 运行。

1. 首次运行复制 `.env.example` 为 `.env`，填写独立的数据库密码、管理员密码和至少 32 字节的随机 JWT 密钥。保留数据库名 `techflow`。若端口 3306 被占用，修改 `MYSQL_PORT`。
2. 设置 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` 和 `RABBITMQ_HOST`、`RABBITMQ_PORT`、`RABBITMQ_USER`、`RABBITMQ_PASSWORD`。默认端口为 6379 和 5672。运行 `docker compose --env-file .env -f docker/docker-compose.yml --profile core up -d`。首次使用空卷时，MySQL 按顺序执行 `docker/mysql/01_schema.sql` 和 `02_seed.sql`。使用独立 MySQL 8.0 时可按相同顺序导入两份 SQL，授予应用账户该库的权限，时区设为 +08:00，并单独启动 Redis 和 RabbitMQ。
3. 在后端终端加载环境变量。示例按每行一个无引号的键值对读取。

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Z_]+=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item -Path "Env:$name" -Value $value
}
Set-Location backend
mvn -DskipTests compile
mvn test
mvn spring-boot:run
```

4. 在另一终端进入 `frontend`，依次执行 `npm ci`、`npm run build` 和 `npm run dev`。访问 [文章列表](http://localhost:5173/) 和 [Swagger UI](http://localhost:8080/swagger-ui.html)。开发代理默认使用后端 8080 端口。
5. 在第三个终端从根目录加载第 3 步的环境变量，确保 `mysql.exe` 在 PATH 中，执行 `./scripts/verify_m1.ps1`。复跑时指定新用户名，例如 `./scripts/verify_m1.ps1 -Username u_test2`。脚本写入真实用户、文章、点赞和两级评论，建议使用独立验收库。

## 初始化与运行边界

SQL 提供 16 张表、4 个分类、10 个标签和 1 个演示活动。应用启动器首次创建管理员时读取环境变量并写入 BCrypt 哈希，文章表为空时生成 5 篇文章及标签关系。测试使用独立的真实 MySQL 和 Redis 实例。M1 测试事务回滚，M2 并发测试在异步落库后清理本次创建的活动、通知、领取记录与用户。初始化数据和文章访问统计会保留。

Redis 保存刷新凭证哈希、有效访问凭证 ID、登出黑名单和发文幂等键。升级后原 M1 会话需重新登录。登录按 IP 每分钟限 20 次，领取按用户每秒限 3 次。点赞、收藏通过 MySQL 唯一索引防重，关系和计数在同一事务内修改。

详情与预览使用禁用原生 HTML 的 Markdown 渲染器和 DOMPurify 白名单。正文中需要展示的 HTML 标签请先转义。

## M2 验收

在后端目录执行 `mvn test`。保留默认 `CACHE_L1_ENABLED=true`。M2Test 验证正负缓存、跨订阅失效、200 个用户竞争 20 个名额，以及同一用户并发 20 次。并发测试直接调用业务服务，独立验证 Lua 去重。HTTP 入口超过速率时先返回 42901。

- 连续两次请求 `GET /api/v1/articles/999999999`，冷启动时日志依次出现 `source=MySQL` 和 `source=Redis value=__NULL__`。空值有效期 120 秒。已发布文章的公共内容进入缓存，登录用户的点赞、收藏和编辑权限按请求计算。
- 访问文章后，首页热榜按上海日期更新。浏览、点赞、收藏和评论的分值分别为 1、2、3、4。取消互动时扣回对应分值。匿名访客按 IP、登录用户按用户 ID 计入 HyperLogLog。
- 在 `/campaigns` 查看余量、领取和核对个人凭证。管理员可通过 `POST /api/v1/admin/campaigns` 提交 title、description、totalQuota、startTime、endTime，时间用 ISO-8601 UTC。活动创建和应用启动时预热库存。
- 领取通过 Lua 预扣，收到 RabbitMQ 投递确认后返回 PROCESSING。消费者在同一事务里记录消费日志、扣减 MySQL 余量、增加版本、生成领取记录和通知。

## M4 配置与验收

1. 保留核心服务。设置独立的 `QDRANT_API_KEY`，运行 `docker compose --env-file .env -f docker/docker-compose.yml --profile core --profile full up -d qdrant`。Qdrant 1.11.3 默认在本机开放 HTTP 6333 和 gRPC 6334。后端使用 gRPC。首次写入时创建 `QDRANT_COLLECTION`，更换嵌入模型需使用新集合并重新索引文档。
2. Spring AI 1.0.3 使用 OpenAI 兼容接口。配置 `LLM_BASE_URL`、`LLM_CHAT_MODEL`、`LLM_API_KEY` 和 `EMBEDDING_BASE_URL`、`EMBEDDING_MODEL`、`EMBEDDING_API_KEY`，重新加载环境变量并启动后端。私有资料会发给配置的模型服务，使用可信端点。本地 Ollama 验收使用同一地址 `http://127.0.0.1:11439`，分别使用 `qwen2.5:7b-instruct-q4_K_M` 和 `bge-m3:latest`。需先用该端口启动 Ollama，两个密钥变量均填本地专用非空值。留空或将聊天密钥设为 `placeholder` 时，对话返回 HTTP 503 和业务码 50301。
3. 登录后在 `/kb` 上传不超过 20 MB 的 PDF、UTF-8 Markdown 或文本。默认私有，仅管理员可上传公开文档。文件存入 `UPLOAD_DIR`，路径相对后端工作目录。等待索引完成后，在 `/ai` 选择知识库问答并点击来源查看片段。学习规划最多调用四次工具，通过当前用户身份读取已有学习记录。
4. 在独立验收环境中预先发布至少三篇含 Redis 的文章。后端启动后，在仓库根目录执行 `node scripts/m4.mjs`。脚本注册两个测试账号，上传私有笔记，验证本人命中、跨用户检索和会话隔离，删除笔记，再用两条验收题核对 Agent 事件顺序及历史记录，最后验证普通对话。测试账号和会话保留在验收库中。模型输出和 token 数随推理变化。

## M3 验收

1. 使用独立验收库和队列，在启动后端前运行 `mvn test`。M3Test 将同一条领取消息投递两次，等待重复消费日志，检查消费记录、通知、领取、版本和余量。RabbitMQ 管理页在 [localhost:15672](http://localhost:15672/)。
2. 默认 `SEARCH_ENGINE=mysql`。要使用 Elasticsearch，执行 `docker compose --env-file .env -f docker/docker-compose.yml --profile core --profile full up -d --build`，等待 ES 健康。镜像构建安装匹配 8.13.4 的 IK 插件。设置 `SEARCH_ENGINE=es`、`ES_URIS=http://localhost:9200`，重新加载环境变量并重启后端。
3. 启动时创建索引 `tf_articles_v1` 与别名 `tf_articles`，同步存量文章。每 5 分钟核对最近一小时变更。发布一篇标题和摘要均含 Redis 的文章，在后端查找 `MQ confirmed route=article.published`，待索引刷新后请求 `GET /api/v1/search/articles?q=Redis`，检查 engine 和高亮字段。在首页搜索框中可按分类、标签及排序筛选。点击导航栏“通知”查看未读消息、单条或全部标为已读。
4. 切回 `SEARCH_ENGINE=mysql` 并重启，重复查询应返回 mysql 和非空结果。ES 运行时不可用时也会回退到 MySQL。

文章与互动在事务提交后异步发布。消息持久化，消费成功后手动 ACK。失败消息经 1、5、15 秒的延迟队列返回原业务队列，最终失败进入 `tf.queue.dlq`。排查时按 requestId、msgId 和业务 ID 对照日志。修复后保留原 msgId 重放。对领取消息，连接失败或无路由时归还预扣名额。确认超时或进入死信时，需先核实消费日志和领取记录，再决定重放或人工补偿，避免重复归还。文章投递失败可通过索引对账修复，站内通知的生产端失败需根据日志人工核查。
