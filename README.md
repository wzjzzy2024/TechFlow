# TechFlow · v0.2.0

TechFlow 提供技术文章、Markdown 编辑、互动、双 Token 登录和管理员接口。M2 加入 Caffeine 与 Redis 多级缓存、今日热榜、日 UV、滑动窗口限流及限量活动。

## 本地运行

使用 Temurin 21、Maven 3.9.x、MySQL 8.0、Redis 7.2 Alpine、Node.js 20+ 和 npm。以下命令从仓库根目录使用 PowerShell 7 运行。

1. 首次运行复制 `.env.example` 为 `.env`，填写独立的数据库密码、管理员密码和至少 32 字节的随机 JWT 密钥。保留数据库名 `techflow`。若端口 3306 被占用，修改 `MYSQL_PORT`。
2. 设置 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`，端口默认 6379。运行 `docker compose --env-file .env -f docker/docker-compose.yml --profile core up -d mysql redis`。首次使用空卷时，MySQL 按顺序执行 `docker/mysql/01_schema.sql` 和 `02_seed.sql`。使用独立 MySQL 8.0 时可按相同顺序导入两份 SQL，授予应用账户该库的权限，时区设为 +08:00，并单独启动 Redis。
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
- 领取成功先返回 PROCESSING。M2 使用进程内 Spring 异步事件，事务内扣减 MySQL 余量、增加版本、生成唯一领取记录和通知。写入失败重试 3 次，确认未落库后补回 Redis 库存。进程在事件处理前异常退出可能遗失待处理事件，需核对 Redis 预扣与 MySQL 记录。
