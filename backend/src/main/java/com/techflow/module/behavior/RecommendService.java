package com.techflow.module.behavior;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.article.*;
import com.techflow.module.article.ArticleService.View;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class RecommendService {
    private final BehaviorMapper mapper;
    private final ArticleService articles;
    private final ArticleTraffic traffic;

    public RecommendService(BehaviorMapper mapper, ArticleService articles, ArticleTraffic traffic) {
        this.mapper = mapper;
        this.articles = articles;
        this.traffic = traffic;
    }

    public record Action(@Positive Long articleId,
        @NotBlank @Pattern(regexp="VIEW|LIKE|FAVORITE|COMMENT|SEARCH|STUDY") String actionType,
        @PositiveOrZero Integer durationSec, @Size(max=128) String keyword) {}

    public void report(Action input) {
        if ("SEARCH".equals(input.actionType())) {
            if (input.keyword() == null || input.keyword().isBlank() || input.articleId() != null)
                throw new BizException(ErrorCode.INVALID);
        } else {
            if (input.articleId() == null) throw new BizException(ErrorCode.INVALID);
            articles.published(input.articleId(),false);
        }
        mapper.insert(SecurityUtils.getCurrentUserId(),input);
    }

    public List<View> recommend(int limit, Long category) {
        PageResult.offset(1,limit);
        var user = SecurityUtils.current();
        if (user == null) {
            var hot = traffic.hot(50).stream().filter(v -> category == null || category == v.categoryId()).limit(limit).toList();
            return hot.isEmpty() ? articles.list(1,limit,category,null,"hot").items() : hot;
        }
        var weights = new HashMap<String,Long>();
        mapper.interests(user.id()).forEach(i -> weights.put(i.name(),i.weight()));
        long peak = weights.values().stream().mapToLong(Long::longValue).max().orElse(1);
        var candidates = articles.list(1,50,category,null,"latest").items();
        double max = candidates.stream().mapToDouble(View::hotScore).max().orElse(0);
        Instant now = Instant.now();
        Map<Long,Double> scores = new HashMap<>();
        for (View v : candidates) {
            double match = v.tags().stream().mapToLong(t -> weights.getOrDefault(t,0L)).max().orElse(0)/(double)peak;
            long hours = Math.max(0,Duration.between(v.publishedAt(),now).toHours());
            scores.put(v.id(),score(match,max > 0 ? v.hotScore()/max : 0,hours));
        }
        return candidates.stream().sorted(Comparator.comparingDouble((View v) -> scores.get(v.id())).reversed())
            .limit(limit).toList();
    }

    static double score(double interest, double heat, long hours) {
        return 0.5 * interest + 0.3 * heat + 0.2 * Math.exp(-hours / 168.0);
    }
}
