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

    public ArticleController(ArticleService articles, ArticleSubmission submissions) {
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
    Result<View> get(@PathVariable long id) { return Result.ok(articles.detail(id, SecurityUtils.current())); }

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
