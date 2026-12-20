package com.techflow.module.article;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.*;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils.Principal;
import com.techflow.module.article.ArticleService.View;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class ArticleCacheService {
    public record Changed(long id) {}
    public static final String CHANNEL = "tf:channel:cache:evict";
    private static final String NEGATIVE = "__NULL__";
    private static final Logger log = LoggerFactory.getLogger(ArticleCacheService.class);
    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>("""
        if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) end
        return 0
        """, Long.class);
    private static final DefaultRedisScript<Long> FILL = new DefaultRedisScript<>("""
        if redis.call('GET',KEYS[1]) ~= ARGV[1] then return 0 end
        redis.call('SET',KEYS[2],ARGV[2],'EX',ARGV[3])
        return 1
        """, Long.class);

    private final Cache<Long, View> local = Caffeine.newBuilder().maximumSize(1000)
        .expireAfterWrite(Duration.ofSeconds(60)).build();
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ArticleService articles;
    private final ArticleMapper mapper;
    private final ArticleTraffic traffic;
    @Value("${techflow.cache.l1-enabled}") private boolean enabled;
    @Value("${CACHE_ENABLED:true}") private boolean cacheEnabled;
    @Value("${techflow.cache.article-ttl-seconds}") private int ttl;
    @Value("${techflow.cache.article-ttl-jitter-seconds}") private int jitter;
    @Value("${techflow.cache.null-ttl-seconds}") private int negativeTtl;

    public ArticleCacheService(StringRedisTemplate redis, ObjectMapper json, ArticleService articles,
                               ArticleMapper mapper, ArticleTraffic traffic) {
        this.redis = redis;
        this.json = json;
        this.articles = articles;
        this.mapper = mapper;
        this.traffic = traffic;
    }

    public View detail(long id, Principal actor, String visitor) {
        View view = load(id);
        boolean editable = actor != null && (actor.admin() || actor.id() == view.authorId());
        if (view.status() != 1 && !editable) throw new BizException(ErrorCode.NOT_FOUND);
        if (view.status() == 1) traffic.visit(id, visitor, MDC.get("requestId"));
        if (actor == null) return view;
        return new View(id, view.authorId(), view.categoryId(), view.title(), view.summary(), view.contentMd(),
            view.coverUrl(), view.status(), view.viewCount(), view.likeCount(), view.favoriteCount(),
            view.commentCount(), view.hotScore(), view.publishedAt(), view.tags(), mapper.liked(id, actor.id()),
            mapper.favorited(id, actor.id()), editable);
    }

    private View load(long id) {
        if (!cacheEnabled) {
            View direct = articles.snapshot(id);
            if (direct == null) throw new BizException(ErrorCode.NOT_FOUND);
            return direct;
        }
        // Caffeine serializes fills and invalidations for the same key.
        if (!enabled) return readThrough(id);
        View view = local.get(id, this::readThrough);
        if (view.status() != 1) local.invalidate(id);
        return view;
    }

    private View readThrough(long id) {
        String key = "tf:article:detail:" + id;
        String lock = "tf:lock:article:" + id;
        String owner = UUID.randomUUID().toString();
        try {
            String value = redis.opsForValue().get(key);
            if (value != null) return decode(id, value);
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, owner, Duration.ofSeconds(10)))) {
                try {
                    value = redis.opsForValue().get(key);
                    if (value != null) return decode(id, value);
                    log.info("article={} source=MySQL", id);
                    View view = articles.snapshot(id);
                    if (view == null) {
                        fill(lock, key, owner, NEGATIVE, negativeTtl);
                        throw new BizException(ErrorCode.NOT_FOUND);
                    }
                    if (view.status() == 1) {
                        fill(lock, key, owner, json.writeValueAsString(view),
                            ttl + ThreadLocalRandom.current().nextInt(jitter + 1));
                    }
                    return view;
                } finally {
                    redis.execute(UNLOCK, List.of(lock), owner);
                }
            }
            for (int attempt = 0; attempt < 3; attempt++) {
                Thread.sleep(50);
                value = redis.opsForValue().get(key);
                if (value != null) return decode(id, value);
            }
            throw new BizException(ErrorCode.RATE_LIMIT, "文章加载中，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCode.INTERNAL);
        } catch (JsonProcessingException e) {
            log.error("Article cache serialization failed id={}", id, e);
            throw new BizException(ErrorCode.INTERNAL);
        }
    }

    private void fill(String lock, String key, String owner, String value, int seconds) {
        redis.execute(FILL, List.of(lock, key), owner, value, Integer.toString(seconds));
    }

    private View decode(long id, String value) throws JsonProcessingException {
        if (NEGATIVE.equals(value)) {
            log.info("article={} source=Redis value=__NULL__", id);
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return json.readValue(value, View.class);
    }

    public void invalidate(long id) { local.invalidate(id); }

    @TransactionalEventListener
    public void afterCommit(Changed event) {
        long id = event.id();
        try {
            redis.delete(List.of("tf:article:detail:" + id, "tf:lock:article:" + id));
            redis.convertAndSend(CHANNEL, Long.toString(id));
        } catch (RuntimeException e) {
            log.error("Article invalidation failed id={}", id, e);
        } finally {
            invalidate(id);
        }
    }
}
