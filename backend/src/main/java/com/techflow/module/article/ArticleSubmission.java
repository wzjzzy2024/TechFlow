package com.techflow.module.article;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.article.ArticleService.*;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class ArticleSubmission {
    private record Key(long userId, String value) {}
    private record Entry(Instant expiresAt) {}
    private final ConcurrentHashMap<Key, Entry> requests = new ConcurrentHashMap<>();
    private final ArticleService articles;

    public ArticleSubmission(ArticleService articles) { this.articles = articles; }

    public Saved create(Write dto, long userId, String value) {
        if (value == null) return articles.create(dto, userId);
        if (value.isBlank() || value.length() > 128) throw new BizException(ErrorCode.INVALID, "Idempotency-Key 长度无效");
        Key key = new Key(userId, value);
        Entry reservation = new Entry(Instant.now().plusSeconds(600));
        requests.compute(key, (ignored, previous) -> {
            if (previous != null && previous.expiresAt().isAfter(Instant.now())) throw new BizException(ErrorCode.DUPLICATE);
            return reservation;
        });
        try {
            return articles.create(dto, userId);
        } catch (RuntimeException e) {
            requests.remove(key, reservation);
            throw e;
        }
    }

    @Scheduled(fixedDelay=60_000)
    void purge() { requests.values().removeIf(entry -> !entry.expiresAt().isAfter(Instant.now())); }
}
