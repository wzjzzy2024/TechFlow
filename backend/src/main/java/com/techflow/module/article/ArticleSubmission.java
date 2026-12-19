package com.techflow.module.article;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.article.ArticleService.*;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

@Service
public class ArticleSubmission {
    private final ArticleService articles;
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> CANCEL = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
        return 0
        """, Long.class);

    public ArticleSubmission(ArticleService articles, StringRedisTemplate redis) {
        this.articles = articles;
        this.redis = redis;
    }

    public Saved create(Write dto, long userId, String value) {
        if (value == null) return articles.create(dto, userId);
        if (value.isBlank() || value.length() > 128) throw new BizException(ErrorCode.INVALID, "Idempotency-Key 长度无效");
        String key = "tf:idem:" + userId + ":article:" + value;
        String owner = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, owner, Duration.ofMinutes(10)))) {
            throw new BizException(ErrorCode.DUPLICATE);
        }
        try {
            return articles.create(dto, userId);
        } catch (RuntimeException e) {
            redis.execute(CANCEL, List.of(key), owner);
            throw e;
        }
    }
}
