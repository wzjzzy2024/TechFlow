# Qdrant 版本检查告警

## 适用范围

TechFlow v0.5.0 使用 Qdrant Java 客户端 1.13.0 和服务端 1.11.3。启用 API Key 后，首次索引文档时可能出现以下日志。

```text
Failed to obtain server version. Unable to check client-server compatibility. Set checkCompatibility=false to skip version check.
```

## 原因与处理

[SpringAiConfig.java](../backend/src/main/java/com/techflow/config/SpringAiConfig.java) 先调用 `QdrantGrpcClient.newBuilder(channel, true)`，再调用 `withApiKey`。核对本地客户端 1.13.0 字节码可见，第二个参数决定关闭客户端时是否关闭通道。构造 Builder 时就已发起版本探测，此时尚未附加业务请求使用的密钥。

在隔离项目 `tfcheck02` 上对同一个 gRPC HealthCheck 做了对照。匿名请求返回 `UNAUTHENTICATED`，带项目密钥的请求返回 `1.11.3`。这能解释本次告警。遇到相同日志时，先在受信环境核查 gRPC 端口、密钥配置和带认证的健康检查，不要打印密钥或关闭认证。

保留默认检查。三参数重载 `newBuilder(channel, true, false)` 可以跳过探测，但无法证明版本兼容。当前客户端与服务端相差两个次版本，后续调整版本矩阵时应重新验证。不要仅凭此告警判定服务不可用，也不要忽略后续 RPC 失败、文档进入 FAILED 或检索无引用等问题。

## 本次验证范围

空卷启动后上传私有测试文件 `qinglan.md`，状态从 PENDING 经 INDEXING 到 READY，生成 1 个分块。RAG 流返回 citation、delta 和 done，引用命中文档及批次编号。随后文档删除接口成功。未覆盖所有 gRPC 方法、跨版本迁移或向量物理清除。
