package com.techflow.module.article;

import com.techflow.module.article.ArticleService.View;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import java.time.*;
import java.util.*;
import org.slf4j.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class ArticleTraffic {
    private static final Logger log = LoggerFactory.getLogger(ArticleTraffic.class);
    private static final String HOT = "tf:article:hot:daily";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DefaultRedisScript<Long> RECORD = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[2]) ~= ARGV[1] then
            redis.call('DEL', KEYS[1])
            redis.call('SET', KEYS[2], ARGV[1])
        end
        redis.call('ZINCRBY', KEYS[1], ARGV[2], ARGV[3])
        redis.call('EXPIRE', KEYS[1], 172800)
        redis.call('EXPIRE', KEYS[2], 172800)
        if #KEYS == 3 then
            redis.call('PFADD', KEYS[3], ARGV[4])
            redis.call('EXPIRE', KEYS[3], 604800)
        end
        return 1
        """, Long.class);
    private final StringRedisTemplate redis;
    private final ArticleService articles;

    public ArticleTraffic(StringRedisTemplate redis, ArticleService articles) {
        this.redis = redis;
        this.articles = articles;
    }

    @Async
    public void visit(long id, String visitor, String requestId) {
        try (var ignored = MDC.putCloseable("requestId", requestId)) {
            try {
                String day = LocalDate.now(ZONE).toString();
                String uv = "tf:article:uv:" + id + ":" + day;
                redis.execute(RECORD, List.of(HOT, HOT + ":date", uv), day, "1", Long.toString(id), visitor);
            } catch (RuntimeException e) {
                log.error("Failed to record article visit id={}", id, e);
            }
        }
    }

    public record Points(long id, int delta) {}

    @org.springframework.transaction.event.TransactionalEventListener
    public void record(Points points) {
        try {
            redis.execute(RECORD, List.of(HOT, HOT + ":date"), LocalDate.now(ZONE).toString(),
                Integer.toString(points.delta()), Long.toString(points.id()));
        } catch (RuntimeException e) {
            log.error("Failed to update ranking id={}", points.id(), e);
        }
    }

    public List<View> hot(int limit) {
        if (limit < 1 || limit > 50) throw new BizException(ErrorCode.INVALID);
        if (!LocalDate.now(ZONE).toString().equals(redis.opsForValue().get(HOT + ":date"))) return List.of();
        var result = new ArrayList<View>();
        for (String member : redis.opsForZSet().reverseRange(HOT, 0, limit - 1)) {
            View view = articles.snapshot(Long.parseLong(member));
            if (view != null && view.status() == 1) result.add(view);
            else redis.opsForZSet().remove(HOT, member);
        }
        return result;
    }
}
