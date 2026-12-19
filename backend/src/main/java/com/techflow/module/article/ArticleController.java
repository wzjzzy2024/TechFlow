package com.techflow.module.article;

import com.techflow.common.api.*;
import com.techflow.common.util.SecurityUtils;
import com.techflow.module.article.ArticleService.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/articles")
public class ArticleController {
    private final ArticleService articles;
    private final ArticleSubmission submissions;

    private final ArticleCacheService cache;
    private final ArticleTraffic traffic;

    public ArticleController(ArticleService articles, ArticleSubmission submissions, ArticleCacheService cache,
                             ArticleTraffic traffic) {
        this.cache = cache;
        this.traffic = traffic;
        this.articles = articles;
        this.submissions = submissions;
    }

    @GetMapping
    Result<PageResult<View>> list(@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="10") int pageSize, @RequestParam(required=false) Long categoryId,
            @RequestParam(required=false) String tag, @RequestParam(defaultValue="latest") String sort) {
        return Result.ok(articles.list(page, pageSize, categoryId, tag, sort));
    }

    @GetMapping("/{id}")
    Result<View> get(@PathVariable long id, jakarta.servlet.http.HttpServletRequest request) {
        var actor = SecurityUtils.current();
        return Result.ok(cache.detail(id, actor, actor == null ? "ip:" + request.getRemoteAddr() : "user:" + actor.id()));
    }

    @GetMapping("/hot")
    Result<java.util.List<View>> hot(@RequestParam(defaultValue="10") int limit) {
        return Result.ok(traffic.hot(limit));
    }

    @PostMapping
    Result<Saved> post(@Valid @RequestBody Write dto, @RequestHeader(name="Idempotency-Key", required=false) String key) {
        return Result.ok(submissions.create(dto, SecurityUtils.current().id(), key));
    }

    @PutMapping("/{id}")
    Result<Saved> put(@PathVariable long id, @Valid @RequestBody Write dto) {
        return Result.ok(articles.update(id, dto, SecurityUtils.current()));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@PathVariable long id) {
        articles.delete(id, SecurityUtils.current());
        return Result.ok(null);
    }
}
