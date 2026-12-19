# TechFlow —— 自动化验收清单与压测指南

**使用说明**：编码 Agent 在每个里程碑（M1–M5）结束前，必须按本文件执行对应测试并输出真实结果（通过/失败与日志摘要），严禁未经验证直接宣告完成。

---

## 一、分里程碑冒烟验收脚本（`curl` 模板）

假设服务运行于 `http://localhost:8080`。

### M1 验收（认证、RBAC、CRUD、幂等点赞）

```bash
# 1. 未登录访问个人信息 -> 预期 HTTP 401, code=40101
curl -i http://localhost:8080/api/v1/users/me

# 2. 注册普通用户
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"u_test1","email":"u_test1@example.com","password":"Password123!","nickname":"测试用户1"}'

# 3. 登录并保存 accessToken（手动或用 jq 提取）
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"account":"u_test1","password":"Password123!"}' | jq -r '.data.accessToken')

# 4. 普通用户访问管理员接口 -> 预期 HTTP 403, code=40301
curl -i -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/admin/users

# 5. 发布文章
ARTICLE_ID=$(curl -s -X POST http://localhost:8080/api/v1/articles \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"title":"M1冒烟测试文章","categoryId":1,"tags":["Java"],"summary":"摘要","contentMd":"# 内容","status":1}' | jq -r '.data.id')

# 6. 连续点赞 5 次 -> 数据库 article_like 中应只有 1 条记录，like_count 应为 1
for i in 1 2 3 4 5; do
  curl -s -X POST -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/v1/articles/${ARTICLE_ID}/like"
done
```

### M2 验收（缓存防护与高并发抢名额）

1. **缓存穿透测试**：连续请求两次 `GET /api/v1/articles/999999999`
   - 第一次：查库无结果 -> Redis 写入 `tf:article:detail:999999999 = "__NULL__"`（TTL ~120s）-> 返回 `40401`。
   - 第二次：日志确认**未查询 MySQL**，直接命中空值缓存返回 `40401`。
2. **高并发抢名额单元测试（必写 JUnit 测试）**：
   - 预热库存 `remaining_quota = 20`。
   - 使用 `ExecutorService(200)` + `CountDownLatch` 模拟 200 个不同用户同时执行 `claim`。
   - 断言：`successCount == 20`、`soldOutCount == 180`、`Redis remaining == 0`；等待异步消费完成后断言：`MySQL campaign.remaining_quota == 0`、`COUNT(campaign_claim) == 20`。
3. **同一用户并发重复抢领测试**：
   - 同 1 个用户发起 20 个并发请求，断言仅 `1` 次成功，其余返回 `40902`。

### M3 验收（MQ 可靠性/幂等与搜索降级）

1. **MQ 消费幂等测试**：构造同一 `msgId` 投递两次，断言 `mq_consume_log` 仅 1 条记录，站内信 `notification` 仅生成 1 条。
2. **搜索切换测试**：
   - `SEARCH_ENGINE=mysql` 时调用 `GET /api/v1/search/articles?q=Redis` → 返回 `engine: "mysql"` 且结果非空。
   - `SEARCH_ENGINE=es` 时（启动 `full` profile）调用同接口 → 返回 `engine: "elasticsearch"` 且包含 `titleHighlight`（含 `<em>` 标签）。

### M4 验收（RAG 权限隔离与 Agent SSE 流）

1. **越权隔离测试（必写）**：
   - 用户 A 上传私有笔记（`scope=PRIVATE`），内容包含唯一暗号 `SECRET_ALPHA_2026`。
   - 等待 `parse_status == READY`。
   - 用户 B 调用 RAG 检索/提问 `SECRET_ALPHA_2026` → 断言结果中**绝不包含**用户 A 的片段。
2. **SSE 事件顺序验证**：
   ```bash
   curl -N -X POST http://localhost:8080/api/v1/ai/chat/stream \
     -H "Authorization: Bearer $TOKEN" \
     -H "Content-Type: application/json" \
     -d '{"sessionId":1,"mode":"AGENT","message":"根据我最近的学习记录推荐3篇Redis文章并制定学习计划"}'
   ```
   确认流式输出依次包含：`event: meta`、`event: tool_start`、`event: tool_result`、`event: delta`、`event: done`。

### M5 验收（Docker Compose 一键部署）

```bash
cp .env.example .env
# 在 .env 中填入真实密码、JWT_SECRET、以及可选 LLM_API_KEY
docker compose -f docker/docker-compose.yml --env-file .env --profile core --profile app up -d --build
# 验证健康与前端可达
curl -I http://localhost/
curl -s http://localhost/api/v1/categories
```

---

## 二、压测方案模板（k6 脚本示例）

可保存为 `scripts/k6_or_jmeter/article_detail.js`，对比 **无缓存（直查 MySQL）** 与 **开启 L1+L2 缓存**：

```javascript
import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  stages: [
    { duration: '15s', target: 50 },
    { duration: '30s', target: 200 },
    { duration: '15s', target: 0 },
  ],
};

export default function () {
  const res = http.get('http://localhost:8080/api/v1/articles/1');
  check(res, {
    'status is 200': (r) => r.status === 200,
    'code is 0': (r) => JSON.parse(r.body).code === 0,
  });
  sleep(0.05);
}
```

### `docs/benchmark-report.md` 数据记录表（只填真实测量值）

| 场景 | 并发 VU | 持续时间 | 平均延迟 (ms) | P95 (ms) | P99 (ms) | QPS (RPS) | 错误率 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 文章详情（无缓存） | `[待填]` | 60s | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 文章详情（Redis） | `[待填]` | 60s | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 文章详情（L1+L2） | `[待填]` | 60s | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 限量活动抢领（Lua+MQ） | `[待填]` | 60s | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |
| 文章全文检索（ES） | `[待填]` | 60s | `[待填]` | `[待填]` | `[待填]` | `[待填]` | `[待填]` |

---

## 三、最终 GitHub `README.md` 必含章节结构

1. **项目简介与核心亮点**（一句话定位 + 在线演示/截图占位）
2. **系统架构图**（直接使用 Mermaid 流程图）
3. **技术栈与选型理由**（回答“为什么选它”，而不是堆名词）
4. **核心工程实现**（双 Token 刷新、多级缓存一致性、Lua+MQ 抢名额、MQ 幂等、RAG 权限隔离、Agent SSE 流）
5. **快速启动**（`core` 本地轻量启动 / `full` 全栈 Docker Compose 启动）
6. **压测对比数据**（引用真实 `benchmark-report.md`）
7. **目录结构与接口文档入口**（Swagger UI 地址）
