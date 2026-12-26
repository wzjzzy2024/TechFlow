# TechFlow 源码导读与面试追问

基准为 [v0.5.1](https://github.com/wzjzzy2024/TechFlow/tree/v0.5.1)。以下行号从 1 开始，链接指向仓库内源码。压测数字来自 [M5 压测报告](benchmark-report.md)，对应本机固定负载。阅读时先跟一条成功请求，再找出失败时谁负责重试、谁能拒绝请求、哪些状态已经写入。

| 练习顺序 | 先回答这个问题 | 建议断点 |
| --- | --- | --- |
| 第一天 · 文章 | 同一篇文章为什么可以共享内容，不能共享点赞状态？ | `ArticleCacheService.detail` 第 59 行 |
| 第一天 · 抢领 | 返回受理后，哪一步才算发放成功？ | `ClaimWriter.persist` 第 18 行 |
| 第一天 · 搜索 | HTTP 全成功为什么仍要判压测失败？ | `SearchService.search` 第 37 行 |
| 第二天 · RAG | 向量库返回别人的笔记怎么办？ | `RagService.retrieve` 第 49 行 |
| 第二天 · Agent | 模型能指定查询谁的历史吗？ | `AiChatService.Turn.plan` 第 195 行 |

## 1. 文章详情如何扛住热点请求

**沿一次冷读走。** 请求文章 1 时，先取公共快照，再按当前用户补齐个性化字段。

1. [ArticleCacheService.java L58–80](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L58-L80) 的 `detail → load` 先判断缓存总开关。关闭时直接调用 `articles.snapshot`。只关闭 L1 时仍读 Redis。两级都开启时，`local.get(id, this::readThrough)` 合并本进程同一键的加载。[ArticleCacheService.java L36–37](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L36-L37) 配置 Caffeine 最多 1000 条，写入后 60 秒过期。
2. [ArticleCacheService.java L83–114](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L83-L114) 的 `readThrough` 先查 Redis，未命中就用随机 UUID 作锁值，执行有效期 10 秒的 `setIfAbsent`。拿锁后再查一次 Redis，避免等待期间其他实例已经回填。仍未命中才调用 [ArticleService.java L48–54](../backend/src/main/java/com/techflow/module/article/ArticleService.java#L48-L54) 的 `snapshot`。没拿到锁的请求每隔 50 ms 重读一次，三次都没拿到数据就返回 `RATE_LIMIT`，不会集体直查数据库。
3. 查无此文时，Redis 缓存 `__NULL__` 120 秒。[ArticleCacheService.java L124–133](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L124-L133) 的 `decode` 识别该标记后返回 `NOT_FOUND`。已发布文章使用 1800 秒加 0–300 秒随机抖动，见 [application.yml L78–80](../backend/src/main/resources/application.yml#L78-L80)。非发布状态不写入 Redis 正缓存，加载后也会清掉对应 L1。
4. 回到 `detail`，按作者和管理员身份判断编辑权限。登录用户的点赞、收藏按用户查询。两人能共享正文，却可能看到不同按钮。

**沿一次修改走。** [ArticleService.java L67–90](../backend/src/main/java/com/techflow/module/article/ArticleService.java#L67-L90) 发布 `Changed` 事件。[ArticleCacheService.java L136–149](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L136-L149) 的 `afterCommit` 在事务提交后先删 Redis 详情键和锁键，再通过 `tf:channel:cache:evict` 广播文章 ID，最后在 `finally` 清本机 L1。[RedisConfig.java L14–20](../backend/src/main/java/com/techflow/config/RedisConfig.java#L14-L20) 的 `cacheListener` 收到广播后清本实例 L1。这里描述的是发送方执行顺序，订阅者何时完成取决于消息到达时间。

**追问 1：穿透和击穿分别怎么处理？锁超时后，慢请求会不会误删新锁？**

反复查不存在的 ID 属于穿透，短期空值让后续请求停在 Redis。热点正缓存同时失效会引发击穿，靠本机合并加载、跨实例互斥和拿锁后二次读取减少回源。[ArticleCacheService.java L26–34](../backend/src/main/java/com/techflow/module/article/ArticleCacheService.java#L26-L34) 的 `FILL` 和 `UNLOCK` 都在 Lua 内比较 owner。若 A 的锁已过期、B 重新拿锁，A 不能覆盖 B 的缓存或删掉 B 的锁。A 仍可能向自己的请求返回旧快照。

**追问 2：先删 Redis 再广播，能保证所有实例立刻读到新值吗？**

不能。先删 L2 可以降低其他实例清空 L1 后又从 L2 读回旧值的概率。订阅者断线可能错过广播，旧 L1 仍可能留到过期。若 Redis 删除本身失败，代码记录异常并清本机 L1，旧 L2 仍可能被再次读到。因此不能承诺所有旧数据都在 60 秒内消失。

**自测**　对照 [M2Test.java L36–75](../backend/src/test/java/com/techflow/M2Test.java#L36-L75) 的 `negativeCache` 和 `l1L2AndPubSub`，解释为何连续两次 404 只回源一次。热点文章实测 P95 从 4.69 ms 降至 2.68 ms，降约 43%，这个负载只访问文章 1。

## 2. 从抢到名额到拿到凭证

**沿最后一个名额走。** [CampaignService.java L67–80](../backend/src/main/java/com/techflow/module/campaign/CampaignService.java#L67-L80) 的 `claim` 先检查活动状态，调用 `lua.reserve`，构造 `campaign.claim` 消息并等待发布确认，随后返回 `PROCESSING`。此时用户应去领取记录查看最终凭证。

| 阶段 | 源码位置 | 判断与结果 |
| --- | --- | --- |
| Redis 预扣 | [claim_quota.lua L6–22](../backend/src/main/resources/lua/claim_quota.lua#L6-L22)、[CampaignLuaService.java L56–66](../backend/src/main/java/com/techflow/module/campaign/CampaignLuaService.java#L56-L66) | 先用 `SISMEMBER` 查重，已领返回 −1。库存不存在、无效或不足返回 0。可领取时依次 `DECR`、`SADD`，返回 1。Java 将前两种结果映射为重复、售罄。 |
| 发布确认 | [MqProducer.java L40–72](../backend/src/main/java/com/techflow/module/mq/MqProducer.java#L40-L72) | `send` 设置持久化、消息 ID 与 attempt，最多等待确认 10 秒。明确未送达时抛 `Undelivered`，由 `claim` 调用 `release`。 |
| 消费落库 | [MqConsumer.java L32–48](../backend/src/main/java/com/techflow/module/mq/MqConsumer.java#L32-L48)、[MqHandler.java L21–41](../backend/src/main/java/com/techflow/module/mq/MqHandler.java#L21-L41) | `receive` 核对消息体与属性中的 ID。`apply` 在事务中先写消费日志，遇到重复键直接返回，领取分支进入 `claims.persist`。 |
| 发放凭证 | [ClaimWriter.java L15–22](../backend/src/main/java/com/techflow/module/campaign/ClaimWriter.java#L15-L22)、[CampaignMapper.java L39–46](../backend/src/main/java/com/techflow/module/campaign/CampaignMapper.java#L39-L46) | 先查是否领过，按 `remaining_quota>0` 条件扣减并递增版本，再写凭证与通知。更新行数不等于 1 时抛异常，事务回滚。这里没有用旧版本号做比较。 |

**沿失败消息走。** [RabbitConfig.java L14–36](../backend/src/main/java/com/techflow/config/RabbitConfig.java#L14-L36) 的 `topology` 为业务队列配置死信路由及三个带 TTL 的重试队列。[MqConsumer.java L48–68](../backend/src/main/java/com/techflow/module/mq/MqConsumer.java#L48-L68) 读取 attempt，[MqProducer.java L45–46](../backend/src/main/java/com/techflow/module/mq/MqProducer.java#L45-L46) 的 `retry` 保留事件并将 attempt 加一。以能正常解析的消息为例：

| 收到的 attempt | 本次处理失败后的去向 |
| --- | --- |
| 0 | 进入 `.retry.1`，约 1 秒后回到原队列 |
| 1 | 进入 `.retry.5`，约 5 秒后回到原队列 |
| 2 | 进入 `.retry.15`，约 15 秒后回到原队列 |
| 3 | `basicNack(tag,false,false)`，由死信交换机路由至 `tf.queue.dlq` |

重试消息发布成功后才 ACK 原消息。若发布重试消息失败，消费者 NACK 并要求原消息重新入队。无法解析或消息 ID 不一致时，事件为空，直接走死信分支。三次延迟是队列配置，无法保证整个过程恰好 21 秒结束。

**追问 1：Lua 已经原子扣减了，为什么还需要数据库约束和消费日志？**

Lua 只保证 Redis 内的检查与扣减不被其他请求插入。若数据库已提交但 ACK 丢失，同一消息可能再来。[01_schema.sql L171–180](../docker/mysql/01_schema.sql#L171-L180) 中 `mq_consume_log` 以 `(msg_id, consumer_group)` 为主键，同一组跳过重复消息，不同组仍可各自处理。不同消息 ID 对应同一用户和活动时，领取表还有 `(campaign_id,user_id)` 唯一键。消费日志和领取写入在同一事务，失败时一起回滚，重试才有机会成功。

**追问 2：等确认超时，能马上把名额加回去吗？**

不能。明确连接失败或消息无法路由时，代码走补偿分支。确认超时可能只是确认丢了，消息仍会被消费。直接归还会让一个名额被再次预扣。进入死信也不会自动退回名额。排查时按 msgId 及活动、用户核对消费日志、领取表和库存，再决定是否保留原 msgId 重放或人工补偿。预扣后进程崩溃也存在未投递窗口。

**自测**　[M2Test.java L78–99](../backend/src/test/java/com/techflow/M2Test.java#L78-L99) 分别覆盖多人争抢与同一用户并发。[M3Test.java L34–60](../backend/src/test/java/com/techflow/M3Test.java#L34-L60) 的 `twoDeliveriesOneCommit` 两次发布同一事件，检查最终只产生一份业务结果。不要把压测的 97.47 RPS 说成成功发放速度，5679 次请求中仅 20 次受理。

## 3. 搜索压测为什么要看 engine

**先看故障，再读实现。** 首轮 95917 次请求，HTTP 错误率为 0%，却有 15044 次未通过业务断言。当时日志出现 `java.net.BindException: Address not available`。[SearchService.java L27–40](../backend/src/main/java/com/techflow/module/search/SearchService.java#L27-L40) 的 `search` 捕获 ES 异常后转查 MySQL，因此用户可能仍能搜到文章。

1. **连接在哪里创建。** [EsSearchImpl.java L26–44](../backend/src/main/java/com/techflow/module/search/EsSearchImpl.java#L26-L44) 在构造函数中创建 JDK `HttpClient`，指定 HTTP/1.1，经 `JdkClientHttpRequestFactory` 构建共享 `RestClient`。连接超时 2 秒，读取超时 8 秒。
2. **请求在哪里发出。** [EsSearchImpl.java L57–81](../backend/src/main/java/com/techflow/module/search/EsSearchImpl.java#L57-L81) 的 `initialize` 处理索引和别名。`startup` 触发对账。[EsSearchImpl.java L144–176](../backend/src/main/java/com/techflow/module/search/EsSearchImpl.java#L144-L176) 的 `search` 复用同一客户端向 `/tf_articles/_search` 发请求，成功结果标记为 `elasticsearch`。
3. **怎么判断修复有效。** [search.js L5–10](../scripts/k6_or_jmeter/search.js#L5-L10) 每次查询 Redis，检查 HTTP 200、业务码 0、引擎为 ES 且结果非空。M5 同脚本复测 91846 次全部通过。[M3Test.java L70–76](../backend/src/test/java/com/techflow/M3Test.java#L70-L76) 的 `redisSearch` 还验证配置对应的引擎与标题高亮。

**追问 1：为什么访问 ES 会在调用方报地址不可用？换 HTTP/1.1 就够了吗？**

客户端建立出站 TCP 连接也要分配本地端口。短时间频繁新建连接，部分已关闭的连接仍处于 TIME_WAIT，可能耗尽到同一目标可用的临时端口。共享客户端允许后续请求复用已有连接，减少新建连接的次数。关键在于共享和复用，单独指定协议版本无法保证这一点。日志、回退和复测支持这一判断，仓库没有首轮端口占用曲线，不能声称测到了具体峰值。

**追问 2：为什么不能直接比较两轮 RPS，算出 ES 提速百分比？**

首轮一部分请求走了 MySQL，两组实际工作量不同。能确认的是复测全部通过 ES 断言。若要量化连接复用的速度收益，应固定语料、并发曲线和查询，分别记录引擎占比、连接新建速率和延迟分位数，只比较走相同引擎的样本。

**自测**　假设接口返回 200、业务码 0、两篇文章、`engine=mysql`。对照脚本第 8 行解释是哪一项判断失败，以及为什么页面仍能显示内容。

## 4. 私有笔记如何进入 RAG 回答

**先看写入。** [KbIndexer.java L27–47](../backend/src/main/java/com/techflow/module/ai/KbIndexer.java#L27-L47) 的异步 `index` 调用 [KbMapper.java L44–48](../backend/src/main/java/com/techflow/module/ai/KbMapper.java#L44-L48) 的 `start`，只有 PENDING 能切换到 INDEXING。PDF 由 Tika 提取文本，其他文件直接读取。切分为空会失败。每批最多 16 块，经 [RagService.java L57–59](../backend/src/main/java/com/techflow/module/ai/RagService.java#L57-L59) 的 `index` 写入向量库，全部完成才记 READY，异常则记 FAILED。

**再看分块。** [KbIndexer.java L51–71](../backend/src/main/java/com/techflow/module/ai/KbIndexer.java#L51-L71) 的 `split` 先压缩连续空行，再按行首一至六级 Markdown 标题分节。每节使用 `TokenTextSplitter(600, 200, 0, 100000, true)`。代码另用 CL100K_BASE 取上一片正文末尾最多 100 个 token，加换行放到下一片开头。每节重新初始化 overlap。元数据保存 `document_id`、`owner_id`、`scope`、`file_name`、`title`、`section` 和从 0 开始的 `chunk_index`。

**最后看一次提问。** 设用户 22 指定只查询文档 7，而文档 7 属于用户 11 且为私有。

| 位置 | 真正执行的条件 | 在这个例子里的结果 |
| --- | --- | --- |
| [RagService.java L30–42](../backend/src/main/java/com/techflow/module/ai/RagService.java#L30-L42) 的 `retrieve` | 从登录上下文取用户。基础条件是 `(scope=PUBLIC OR owner_id="22")`，再用 AND 叠加可选范围和文档 ID。 | 指定 7 只能缩小候选集，无法授予权限。 |
| [RagService.java L44–54](../backend/src/main/java/com/techflow/module/ai/RagService.java#L44-L54) 的结果循环 | 对每个命中调用 `KbMapper.get`，检查记录存在、状态 READY、公开或本人所有、属于指定 ID 集合。 | 即使向量库返回旧片段，第 49 行也会跳过它。 |
| [AiChatService.java L114–125](../backend/src/main/java/com/techflow/module/ai/AiChatService.java#L114-L125) 的 `Turn.answer` | 用通过校验的片段构造 DOCUMENT 引用和带编号的上下文，填入系统提示词。 | 这份私有资料不会进入本次检索上下文。 |

**追问 1：600 和 100 分别代表什么？为什么不能说每块固定 600 token？**

600 是分割器的目标块大小。标题先划分章节，分割后再补上不超过 100 个 token 的上一片尾部，缓解一句话或一个概念被截断的问题。最后一片可能很短，带前缀的片段也可能超过 600。重叠会增加向量化成本，还可能让相邻结果重复。

**追问 2：已有 Metadata 过滤，为什么还要查 MySQL？如果过滤后不足五条呢？**

索引分批写入，前几个批次成功后仍可能失败。旧向量也可能对应已删除、正在删除或权限已变更的文档。MySQL 复核当前可见性和 READY 状态。[RagService.java L21–25](../backend/src/main/java/com/techflow/module/ai/RagService.java#L21-L25) 将配置限制在 1–5，第 41 行再限制请求值。丢弃不合格命中后直接返回，当前实现没有补查，也没有在 MySQL 重验片段正文。

**自测**　[M4Test.java L34–57](../backend/src/test/java/com/techflow/M4Test.java#L34-L57) 的 `privateHitIsRejectedEvenIfVectorStoreReturnsStaleData` 用模拟向量库故意给两人同一片段。用户 11 能看到一条，用户 22 拿到空列表。测试还核对过滤条件和 topK。这验证了应用侧防线，不能单靠它证明真实向量库执行了过滤。

## 5. Agent 可以选择工具，不能选择登录身份

**先看工具表。** [AiChatService.java L174–181](../backend/src/main/java/com/techflow/module/ai/AiChatService.java#L174-L181) 每轮对话创建 `TechFlowTools`，把本次选定的文档传给构造函数，并按工具名注册回调。模型只看到对外提供的参数。

| 模型调用名 | Java 方法 | 实际边界 |
| --- | --- | --- |
| `search_articles` | [TechFlowTools.java L37–47](../backend/src/main/java/com/techflow/module/ai/TechFlowTools.java#L37-L47) · `searchArticles` | 按主题词和可选分类查文章，最多 5 条。 |
| `get_article_detail` | [TechFlowTools.java L49–55](../backend/src/main/java/com/techflow/module/ai/TechFlowTools.java#L49-L55) · `getArticleDetail` | 传文章 ID，以匿名身份读公开详情，正文预览最多 2000 个 Java 字符单元。 |
| `search_knowledge_base` | [TechFlowTools.java L57–62](../backend/src/main/java/com/techflow/module/ai/TechFlowTools.java#L57-L62) · `searchKnowledgeBase` | 交给 `RagService.retrieve`，沿用所选文档和可见性检查。 |
| `get_user_learning_history` | [TechFlowTools.java L64–71](../backend/src/main/java/com/techflow/module/ai/TechFlowTools.java#L64-L71) · `getUserLearningHistory` | 从 `SecurityUtils.getCurrentUserId()` 取身份，默认最近 14 天、最多 20 条。 |
| `recommend_articles` | [TechFlowTools.java L73–81](../backend/src/main/java/com/techflow/module/ai/TechFlowTools.java#L73-L81) · `recommendArticles` | 取近期学习标签，按候选文章与兴趣标签的重合数排序。 |

**再看一次调用。** [AiChatService.java L63–76](../backend/src/main/java/com/techflow/module/ai/AiChatService.java#L63-L76) 的 `stream` 通过 `DelegatingSecurityContextRunnable` 把认证上下文带到虚拟线程。[AiChatService.java L182–210](../backend/src/main/java/com/techflow/module/ai/AiChatService.java#L182-L210) 的 `Turn.plan` 取模型决定、查找回调、检查参数，发送 `tool_start`，执行工具，记录调用并发送 `tool_result`。成功收集到引用后可提前结束规划。[AiChatService.java L136–166](../backend/src/main/java/com/techflow/module/ai/AiChatService.java#L136-L166) 随后发送引用、流式正文，保存回答并发送 `done`。

**追问 1：用户要求“查用户 11 的历史”，只靠提示词禁止够吗？**

不够。历史工具只接收天数和条数，用户 ID 来自服务端认证上下文。即使模型额外构造顶层 `userId` 或 `user_id`，第 195 行也会在调用之前拒绝。知识库工具继续使用同一登录身份做检索过滤。[M4Test.java L24–30](../backend/src/test/java/com/techflow/M4Test.java#L24-L30) 的 `toolsNeverAcceptUserIdentity` 检查全部五个工具的输入 schema，防止以后误把身份参数暴露出去。

**追问 2：maxSteps=4 是四次模型请求、四个工具，还是每个工具能用四次？**

[application.yml L74–75](../backend/src/main/resources/application.yml#L74-L75) 配置 4，`plan` 取 `Math.min(4,maxSteps)`。规划循环同时限制轮数和已执行的工具数，每个候选调用还会复查预算。框架自动执行关闭，并请求禁用并行调用。第 189 行用 `callbacks.remove` 取出工具，单次回答中同名回调最多执行一次。模型不再请求工具或本轮已收集到引用时可提前停止。最终生成回答另算，不能承诺模型总请求数最多四次。

**自测**　假设模型在同一批中两次请求历史工具。第一次成功后回调已移除，第二次只能得到提示，不能再次查询。推荐工具内部直接调用历史方法属于 Java 方法调用，不额外消耗一次模型工具预算。

---

## 两天后的闭卷检查

合上源码，任选一条链路，在一分钟内说清入口、状态变化、失败处理和一个验证方法。再打开对应测试，指出哪种情况它没有覆盖。能明确说出证据的边界，比背下所有参数更有用。
