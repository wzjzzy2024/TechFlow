package com.techflow.module.article;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils.Principal;
import com.techflow.module.user.UserService;
import com.techflow.module.mq.MqEvent;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ArticleService {
    private final ArticleMapper articles;
    private final CategoryMapper categories;
    private final org.springframework.context.ApplicationEventPublisher events;

    public ArticleService(ArticleMapper articles, CategoryMapper categories,
                          org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.articles = articles;
        this.categories = categories;
    }

    public record Write(@NotBlank @Size(max=128) String title, @NotNull @Positive Long categoryId,
        @Size(max=30) List<@NotBlank @Size(max=32) String> tags, @Size(max=512) String summary,
        @NotBlank @Size(max=500_000) String contentMd, @Size(max=255) String coverUrl,
        @NotNull @Min(0) @Max(2) Integer status) {}
    public record Saved(long id, int status, Instant publishedAt) {}
    public record View(long id, long authorId, long categoryId, String title, String summary,
        String contentMd, String coverUrl, int status, long viewCount, int likeCount,
        int favoriteCount, int commentCount, double hotScore, Instant publishedAt,
        List<String> tags, boolean liked, boolean favorited, boolean editable) {}

    @Transactional(readOnly=true)
    public PageResult<View> list(int page, int size, Long category, String tag, String sort) {
        long offset = PageResult.offset(page, size);
        if (!"latest".equals(sort) && !"hot".equals(sort)) throw new BizException(ErrorCode.INVALID, "sort 必须为 latest 或 hot");
        if (category != null && category < 1) throw new BizException(ErrorCode.INVALID);
        long total = articles.total(category, tag);
        return PageResult.of(articles.list(category, tag, "hot".equals(sort), offset, size).stream()
            .map(article -> view(article, null)).toList(), page, size, total);
    }

    @Transactional(readOnly=true)
    public View snapshot(long id) {
        Article article = articles.selectById(id);
        return article == null ? null : view(article, null);
    }

    @Transactional(readOnly=true)
    public View detail(long id, Principal actor) {
        Article article = find(id);
        if (article.status != 1 && !editable(article, actor)) throw new BizException(ErrorCode.NOT_FOUND);
        return view(article, actor);
    }

    @Transactional(rollbackFor=Exception.class)
    public Saved create(Write dto, long actor) {
        Article article = new Article();
        article.authorId = actor;
        apply(article, dto);
        articles.insert(article);
        addTags(article.id, dto.tags());
        events.publishEvent(new ArticleCacheService.Changed(article.id));
        if (article.status == 1) events.publishEvent(MqEvent.create("article.published", article.id, actor, 0));
        return saved(article);
    }

    @Transactional(rollbackFor=Exception.class)
    public Saved update(long id, Write dto, Principal actor) {
        var article = forEdit(id, actor);
        boolean publishing = article.status != 1 && dto.status() == 1;
        apply(article, dto);
        articles.edit(article);
        articles.clearTags(id);
        addTags(id, dto.tags());
        events.publishEvent(MqEvent.create(publishing ? "article.published" : "article.updated", id, article.authorId, 0));
        events.publishEvent(new ArticleCacheService.Changed(id));
        return saved(article);
    }

    @Transactional(rollbackFor=Exception.class)
    public void delete(long id, Principal actor) {
        forEdit(id, actor);
        articles.deleteById(id);
        events.publishEvent(MqEvent.create("article.deleted", id, actor.id(), 0));
        events.publishEvent(new ArticleCacheService.Changed(id));
    }

    public Article published(long id, boolean lock) {
        Article article = lock ? articles.lock(id) : articles.selectById(id);
        if (article == null || article.status != 1) throw new BizException(ErrorCode.NOT_FOUND);
        return article;
    }

    private Article find(long id) {
        Article article = articles.selectById(id);
        if (article == null) throw new BizException(ErrorCode.NOT_FOUND);
        return article;
    }

    private Article forEdit(long id, Principal actor) {
        Article article = articles.lock(id);
        if (article == null) throw new BizException(ErrorCode.NOT_FOUND);
        if (!editable(article, actor)) throw new BizException(ErrorCode.FORBIDDEN);
        return article;
    }

    private boolean editable(Article article, Principal actor) {
        return actor != null && (actor.admin() || actor.id() == article.authorId);
    }

    private void apply(Article article, Write dto) {
        if (!categories.exists(dto.categoryId())) throw new BizException(ErrorCode.NOT_FOUND, "分类不存在");
        if (dto.coverUrl() != null && !dto.coverUrl().isBlank()
                && !dto.coverUrl().matches("(?i)https?://[^\\s]+")) throw new BizException(ErrorCode.INVALID, "coverUrl 必须使用 HTTP 或 HTTPS");
        article.title = dto.title();
        article.categoryId = dto.categoryId();
        article.summary = dto.summary() == null ? "" : dto.summary();
        // Markdown is plain text. Reject embedded active HTML and unsafe link targets.
        if (!org.jsoup.Jsoup.isValid(dto.contentMd(), org.jsoup.safety.Safelist.none())
                || dto.contentMd().matches("(?is).*\\]\\(\\s*(?:javascript|data|vbscript):.*")) {
            throw new BizException(ErrorCode.INVALID, "正文仅支持安全 Markdown，请转义 HTML 标签");
        }
        article.contentMd = dto.contentMd();
        article.coverUrl = dto.coverUrl();
        article.status = dto.status();
        if (article.status == 1 && article.publishedAt == null) {
            article.publishedAt = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
        }
    }

    private void addTags(long id, List<String> tags) {
        if (tags == null) return;
        for (String tag : tags.stream().map(String::strip).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList()) {
            articles.ensureTag(tag);
            articles.addTag(id, tag);
        }
    }

    private Saved saved(Article article) {
        return new Saved(article.id, article.status, UserService.utc(article.publishedAt));
    }

    private View view(Article article, Principal actor) {
        return new View(article.id, article.authorId, article.categoryId, article.title, article.summary,
            article.contentMd, article.coverUrl, article.status, article.viewCount, article.likeCount,
            article.favoriteCount, article.commentCount, article.hotScore, UserService.utc(article.publishedAt),
            articles.tags(article.id), actor != null && articles.liked(article.id, actor.id()),
            actor != null && articles.favorited(article.id, actor.id()), editable(article, actor));
    }
}
