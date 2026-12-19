package com.techflow.config;

import com.techflow.module.article.*;
import com.techflow.module.auth.AuthService;
import com.techflow.module.user.*;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DataInitializer implements ApplicationRunner {
    private final UserMapper users;
    private final ArticleMapper mapper;
    private final ArticleService articles;
    private final BCryptPasswordEncoder encoder;

    @Value("${techflow.init-admin.username}") private String username;
    @Value("${techflow.init-admin.password}") private String password;

    public DataInitializer(UserMapper users, ArticleMapper mapper, ArticleService articles, BCryptPasswordEncoder encoder) {
        this.users = users;
        this.mapper = mapper;
        this.articles = articles;
        this.encoder = encoder;
    }

    @Override
    @Transactional(rollbackFor=Exception.class)
    public void run(ApplicationArguments args) {
        SysUser admin = users.findUsername(username);
        if (admin == null) {
            if (password.isBlank() || password.startsWith("replace_with_") || password.length() < 8) {
                throw new IllegalArgumentException("Set INIT_ADMIN_PASSWORD before first startup");
            }
            admin = new SysUser();
            admin.username = username;
            admin.nickname = "TechFlow 编辑部";
            admin.email = "admin@techflow.invalid";
            admin.role = "ADMIN";
            admin.passwordHash = encoder.encode(AuthService.validatePassword(password));
            users.insert(admin);
        }
        if (!"ADMIN".equals(admin.role)) throw new IllegalStateException("Administrator username already taken");
        if (mapper.hasRows()) return;
        seed(admin.id, 1, "Spring Security 与双 Token 无感刷新实战", List.of("Java", "Spring Boot"),
            "从两个请求同时过期的例子入手，理解凭证轮换、请求重放与主动登出。", """
            ## 为什么同一秒会刷新两次
            打开详情页会同时请求正文和评论。若访问凭证刚好到期，两次响应都可能携带 40101。让每个请求独自刷新，第二个请求会带着已被轮换的旧凭证到达服务端。

            ## 把并发收敛到一次刷新
            首个请求创建共享 Promise，后续请求等待它完成。服务端验证签名、过期时间和 typ，再原子替换刷新凭证的哈希。客户端保存新凭证后，各自重放原请求一次。

            ## 验证失败路径
            保存旧刷新凭证并再次提交，预期得到 40102。登出后再拿刚撤销的访问凭证请求个人信息，预期得到 40101。刷新接口本身应跳过重试逻辑。
            """);
        seed(admin.id, 2, "Redis 缓存穿透、击穿与雪崩完整防护方案", List.of("Redis", "高并发"),
            "用访问分布区分三类缓存故障，分别设置空值、互斥锁和过期抖动。", """
            ## 先看未命中的键
            大量请求指向不存在的文章时，每次回源都找不到数据。先拦截非法 ID，再给确实不存在的记录写入短期空值。数据库超时必须单独处理，否则正常文章也会被误判为不存在。

            ## 热点只让一个请求回源
            单篇热门文章到期时，使用带租期的互斥锁。持锁者再次检查缓存，再查询数据库并回填。释放锁时原子校验持有者，避免误删下一位请求的锁。

            ## 把过期时间打散
            批量预热时给每个键增加独立随机时间。对比同一时间窗口内的回源量和数据库连接池等待时间，可以判断尖峰是否缓解。
            """);
        seed(admin.id, 2, "Caffeine + Redis 多级缓存与 Pub/Sub 一致性设计", List.of("Redis","Caffeine","高并发"),
            "沿着一次跨实例编辑，追踪本地副本失效的顺序与边界。", """
            ## 读写交错
            实例 A 和 B 都缓存了版本 7。A 将文章更新为版本 8，若在数据库提交前删除缓存，B 仍可能读到版本 7 并写回缓存。

            ## 提交之后再广播
            提交成功后先清共享缓存，再发布文章 ID。每个订阅者按 ID 淘汰自己的本地副本。重复消息只会多做一次淘汰，处理天然幂等。

            ## 断线实验
            暂停 B 的订阅，更新文章并从 B 读取。记录旧内容存在多久。Pub/Sub 无法回放断线期间的消息，因此需要本地过期时间兜底，严格一致的读取可直接查库。
            """);
        seed(admin.id, 2, "RabbitMQ 死信队列、重试与消费幂等落地方案", List.of("RabbitMQ","高并发"),
            "模拟数据库已提交、确认消息却丢失的场景，避免重复写入通知。", """
            ## 重投的时间窗口
            消费者写入通知后连接中断，代理还没有收到 ACK。重新投递是正常行为，业务需要识别此前已经完成的写入。

            ## 同一个事务内记录结果
            以消息 ID 和消费者组作为联合主键。先写消费记录，再写通知，两步共用事务。提交成功后手动确认。重投命中已经提交的唯一键时，跳过重复写入并确认。

            ## 处理持续失败
            短暂连接错误可以退避重试。字段缺失等确定性错误应保留原始消息和错误原因进入死信队列。修复后沿用原消息 ID 重放，验证通知数量。
            """);
        seed(admin.id, 4, "Spring AI + Qdrant 构建带权限隔离的 RAG 知识库", List.of("Spring Boot","RAG","Agent"),
            "让文档权限随片段进入索引，在向量检索阶段阻止跨用户召回。", """
            ## 切分时携带权限
            同一份笔记拆成多个片段后，每个片段都要记录文档 ID、所有者、可见范围和序号。缺少权限元数据的片段应拒绝入库。

            ## 在检索前限定候选集
            从认证上下文读取当前用户。向量查询只允许公共片段或该用户拥有的片段。若先取全局前五条再过滤，其他用户的高分结果会挤掉有权限的片段。

            ## 用双账号验证
            A 上传含唯一短语的私有笔记，B 提问相同短语。分别检查召回片段、模型上下文和引用列表，再用 A 重复查询作为阳性对照。
            """);
    }

    private void seed(long author, long category, String title, List<String> tags, String summary, String body) {
        articles.create(new ArticleService.Write(title, category, tags, summary, body, null, 1), author);
    }
}
