# TechFlow M5 压测报告

2026-12-20 在本机隔离环境执行。下表为通过业务断言的五次独立运行。所有场景的 checks 失败数均为 0。

| 场景 | 峰值目标 VU | 配置时长 | 请求数 | 平均 ms | P95 ms | P99 ms | RPS | 错误率 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 详情直查 MySQL | 200 | 60 s | 106151 | 2.44 | 4.69 | 7.14 | 1831.40 | 0% |
| 详情 Redis | 200 | 60 s | 107534 | 1.72 | 4.03 | 6.54 | 1856.12 | 0% |
| 详情 Caffeine + Redis | 200 | 60 s | 108484 | 1.18 | 2.68 | 4.68 | 1874.99 | 0% |
| 抢领 Lua + MQ | 200 | 60 s | 5679 | 5.48 | 10.65 | 15.80 | 97.47 | 0% |
| 搜索 ES + IK | 200 | 60 s | 91846 | 10.69 | 30.78 | 49.50 | 1549.35 | 0% |

五组的目标峰值均为 200 VU，实际采样峰值均为 `vus.max=199`。热点文章 1 的 P95 从直查 MySQL 的 4.69 ms 降至 L1+L2 的 2.68 ms，按未取整数据计算降幅约 43%。

抢领的 97.47 RPS 包含业务拒绝。活动 8 共 5679 次请求，其中受理 20 次、重复拒绝 1108 次、售罄拒绝 4551 次。预期的 HTTP 409 计入吞吐，单独核验业务码。MySQL 核对总额 20、剩余 0、版本 20、领取记录 20、不同领取用户 20。

原始汇总位于本地 v0.5.0 审计包的 `evidence/k6/`，表中五行依次对应 `direct.json`、`redis5.json`、`l12.json`、`claim5.json`、`esfinal.json`。下文首轮搜索对应 `search5.json`。延迟和 RPS 按原值四舍五入到两位小数。

## 性能调优案例：EsSearchImpl 端口耗尽

1. **发现回退**　首轮搜索共 95917 次，HTTP 错误率为 0%，但有 15044 次未通过 ES 业务断言。MySQL 回退仍能返回 HTTP 200，因此脚本还检查 `engine=elasticsearch` 和结果非空。
2. **定位与修复**　日志出现 `java.net.BindException: Address not available`，并发搜索时可用的本地端口耗尽。[`EsSearchImpl`](../backend/src/main/java/com/techflow/module/search/EsSearchImpl.java) 在构造时创建共享的 JDK HTTP 客户端，通过 `JdkClientHttpRequestFactory` 复用 HTTP/1.1 连接，保留 2 秒连接超时与 8 秒读取超时。
3. **复测**　使用相同脚本再次搜索，91846 次请求全部通过 ES 业务断言，观察到的回退次数为 0。首轮混用了两条查询路径，不能直接比较两轮吞吐量。

## 环境与口径

- Windows、WSL Ubuntu 24.04、Intel Core i9-14900HX，Docker 可见 32 个逻辑 CPU。后端容器内存上限 1 GiB，JVM 堆 256–512 MiB。k6 0.57.0 与服务位于同一台机器，走 Compose 网络直接访问 backend:8080。此处未测外网或 Nginx 延迟。
- 各场景按指南配置 60 秒，15 秒升至 50 VU、30 秒升至 200 VU、15 秒降到 0。表中 200 为目标峰值。RPS 取 k6 的 http_reqs.rate，包含升降阶段，实际采样区间由 k6 记录。延迟为 http_req_duration，错误率为 http_req_failed，额外校验业务响应。
- 三组详情连续请求文章 1，保留 UV 和热榜写入，间隔 50 ms。按 L1+L2、直查、Redis 顺序执行，切换配置后重建后端。未清空 MySQL 缓冲池或模拟大量不同文章。该负载有固定等待时间，吞吐受并发和等待时间约束。
- 抢领用 200 个不同测试身份，每次请求后等待 1 秒。HTTP 200 且 PROCESSING 为预扣受理。HTTP 409 且业务码 40902 或 40903 作为预期业务拒绝单列，其他响应或业务不符会导致阈值失败。数据库发放数另行核对。压测包含大量快速拒绝，吞吐不能解释为每秒成功发放数。
- 搜索固定 Redis 关键词，间隔 50 ms。要求 engine 为 elasticsearch 且匹配非空，MySQL 回退无法通过业务检查。数据量为本地种子及验收数据，结果不代表大规模语料性能。

## 复跑方法

仅在隔离环境运行。按 README 准备环境变量和核心栈。以下命令使用本机 k6，默认地址 http://localhost:8080。容器运行可通过 BASE_URL 指定内部地址。压测脚本位于 scripts/k6_or_jmeter。

1. 在 .env 分别设置 CACHE_ENABLED 与 CACHE_L1_ENABLED 为 false/false、true/false、true/true。每次执行 `docker compose --profile core up -d --wait backend`，随后运行 `k6 run scripts/k6_or_jmeter/article_detail.js`。可用 `--summary-export` 保存各自的独立 JSON。
2. 使用 README 本地运行步骤加载环境变量，在 backend 目录运行 `mvn -Dtest=K6Fixtures test`。该测试通过服务层注册并登录 200 个随机用户、创建一个 20 名额活动，避免将登录耗时计入抢领。回到仓库根目录，用 PowerShell 执行以下命令。临时访问令牌只保存在忽略目录，禁止上传。每次复跑重新创建活动。

   ```powershell
   $campaign = Get-Content .m1-local/campaign.txt
   k6 run -e "CAMPAIGN=$campaign" -e "ACCOUNTS=../../.m1-local/accounts.json" scripts/k6_or_jmeter/claim.js
   ```

3. 启动 full，设置 SEARCH_ENGINE=es 并重建后端。确认搜索接口返回 elasticsearch，执行 `k6 run scripts/k6_or_jmeter/search.js`。
