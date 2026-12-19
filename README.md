# TechFlow · v0.1.0

M1 提供技术文章列表、分类筛选、Markdown 编辑与预览、草稿、发布、收藏、点赞、二级评论、双 Token 登录、用户资料和管理员接口。

## 本地运行

使用 Temurin 21、Maven 3.9.x、MySQL 8.0、Node.js 20+ 和 npm。以下命令从仓库根目录使用 PowerShell 7 运行。

1. 首次运行复制 `.env.example` 为 `.env`，填写独立的数据库密码、管理员密码和至少 32 字节的随机 JWT 密钥。保留数据库名 `techflow`。若端口 3306 被占用，修改 `MYSQL_PORT`。
2. 执行 `docker compose --env-file .env -f docker/docker-compose.yml --profile core up -d mysql`。首次使用空卷时，MySQL 按顺序执行 `docker/mysql/01_schema.sql` 和 `02_seed.sql`。独立 MySQL 8.0 实例也可按相同顺序导入两份 SQL，授予应用账户该库的权限，时区设为 +08:00。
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

SQL 提供 16 张表、4 个分类、10 个标签和 1 个演示活动。应用启动器首次创建管理员时读取环境变量并写入 BCrypt 哈希，文章表为空时生成 5 篇文章及标签关系。集成测试使用真实数据库，测试方法内的写入随事务回滚，启动初始化数据会保留。

M1 按单实例运行。认证过滤器同时验证 JWT 和进程内有效凭证记录。刷新凭证仅保存哈希，轮换时原子替换，登出撤销当前访问凭证并删除该用户的刷新记录。进程重启后需重新登录。登录限流和发文幂等键也以单进程为界。点赞、收藏通过 MySQL 唯一索引防重，关系和计数在同一事务内修改。

详情与预览使用禁用原生 HTML 的 Markdown 渲染器和 DOMPurify 白名单。正文中需要展示的 HTML 标签请先转义。
