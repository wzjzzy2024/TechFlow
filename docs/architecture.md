# TechFlow v0.5.0 架构

```mermaid
flowchart LR
    Browser[Vue 3] --> Nginx
    Nginx --> API[Spring Boot]
    API --> MySQL
    API --> L1[Caffeine]
    L1 --> Redis
    Redis -->|Pub/Sub| L1
    API --> MQ[RabbitMQ]
    MQ --> Worker[应用内消费者]
    Worker --> MySQL
    Worker --> ES[Elasticsearch + IK]
    API --> ES
    API --> AI[Spring AI]
    AI --> Model[对话和嵌入模型]
    AI --> Qdrant
```

## 服务边界

- Nginx 分发 Vue 静态文件，刷新前端路由回退到 index.html。普通 API 代理超时 60 秒，SSE 单独关闭缓冲和缓存，读超时 180 秒。上传入口 25 MB，业务文件上限 20 MB。
- 后端按模块组织。Controller 校验入参，Service 注入当前身份、处理权限和事务，Mapper 绑定参数。数据库以 docker/mysql 中两份脚本为准。外部调用失败通过请求 ID 定位。
- 核心服务走 Compose 内网 DNS。数据库、缓存、MQ、向量库及搜索的宿主端口限回环访问。core 使用 MySQL 搜索。full 加入 ES、Qdrant，模型服务单独配置。

## 从阅读到推荐

文章详情只缓存公共字段，点赞、收藏及编辑权限按当前身份补齐。Redis 互斥回填，空值短期缓存。编辑提交后清理 Redis，通过 Pub/Sub 通知各节点失效本地副本。订阅断连期间，L1 仍依赖 60 秒过期收敛。

已登录用户在详情页累计可见 15 秒，上报 VIEW 和 STUDY。点赞、收藏、评论成功以及搜索也会上报。服务端从 JWT 取用户，不接收客户端指定的用户编号。行为日志用于偏好排序，不作为领取或授权依据。

从近 30 天的文章行为按标签累加权重，学习和收藏各 3，点赞和评论各 2，浏览 1。无文章编号的搜索保留供分析。取分类下最新 50 篇已发布文章，标签匹配为该文最高标签权重除以个人最高权重。热度以候选最高值归一化，新鲜度按 exp(-发布小时数 / 168) 衰减。三项权重依次为 0.5、0.3、0.2。未登录读取今日热榜，无结果回退到数据库热度排序。

## 抢领与异步处理

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as API
    participant R as Redis
    participant Q as RabbitMQ
    participant D as MySQL
    U->>A: 登录后申请名额
    A->>R: Lua 原子查重和预扣
    R-->>A: 成功或业务拒绝
    opt 预扣成功
        A->>Q: 带 msgId 投递
        Q-->>A: Confirm
        A-->>U: PROCESSING
        Q->>A: 投递给消费端
        A->>D: 消费日志、扣库存、凭证和通知同事务
        A-->>Q: 提交后 ACK
    end
```

明确未送达时归还预扣，确认超时先对账。消费幂等依赖消息与消费组联合唯一约束，领取记录另有活动和用户唯一约束。失败依次延迟 1、5、15 秒重试，再转死信。管理页通过 AMQP 查询死信队列待投递数量。今日 AI 请求按数据库当天的用户消息数统计，包含写入后模型调用失败的请求。

## 搜索和 AI

发布、编辑和删除事务完成后异步同步索引。定时对账降低漏投影响，搜索不可用时回退 MySQL。压测会核对 engine，回退请求不计为 ES 成功。

文档保存在独立卷，异步分段后写入 Qdrant。向量查询先过滤公开或本人文档，再核对 MySQL 状态、归属和指定文档范围。工具不接受用户 ID，每轮对话最多调用四次工具。前端用带身份头的 POST 消费 SSE，切换会话时中止请求。引用和工具摘要随回答保存。
