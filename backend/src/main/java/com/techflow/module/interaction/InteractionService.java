package com.techflow.module.interaction;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils.Principal;
import com.techflow.module.article.ArticleService;
import com.techflow.module.mq.MqEvent;
import com.techflow.module.interaction.InteractionMapper.Comment;
import com.techflow.module.user.UserService;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InteractionService {
    private final ArticleService articles;
    private final InteractionMapper mapper;

    private final org.springframework.context.ApplicationEventPublisher events;

    public InteractionService(ArticleService articles, InteractionMapper mapper,
                              org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.articles = articles;
        this.mapper = mapper;
    }

    public record Reaction(boolean active, int count) {}
    public record Input(@NotBlank @Size(max=1024) String content, @PositiveOrZero Long parentId,
                        @Positive Long replyToUserId) {}
    public record Reply(long id, long articleId, long userId, String nickname, long parentId,
                        Long replyToUserId, String content, Instant createdAt, List<Reply> replies) {}

    @Transactional(rollbackFor=Exception.class)
    public Reaction react(long id, long user, boolean like, boolean add) {
        var article = articles.published(id, true);
        int delta;
        if (add) {
            try {
                delta = like ? mapper.like(id, user) : mapper.favorite(id, user);
            } catch (DuplicateKeyException duplicate) {
                // The unique article/user pair already represents the requested state.
                delta = 0;
            }
        } else {
            delta = -(like ? mapper.unlike(id, user) : mapper.unfavorite(id, user));
        }
        if (delta != 0) {
            mapper.counts(id, like ? delta : 0, like ? 0 : delta, 0);
            changed(id, delta * (like ? 2 : 3));
            if (add) events.publishEvent(MqEvent.create(like ? "interaction.like" : "interaction.favorite",
                id, article.authorId, 0));
        }
        return new Reaction(add, (like ? article.likeCount : article.favoriteCount) + delta);
    }

    @Transactional(readOnly=true)
    public PageResult<Reply> list(long id, int page, int size) {
        long offset = PageResult.offset(page, size);
        articles.published(id, false);
        var items = mapper.roots(id, offset, size).stream().map(root -> view(root,
            mapper.replies(id, root.id).stream().map(child -> view(child, List.of())).toList())).toList();
        return PageResult.of(items, page, size, mapper.total(id));
    }

    @Transactional(rollbackFor=Exception.class)
    public Reply post(long id, long user, Input dto) {
        var article = articles.published(id, true);
        Comment comment = new Comment();
        comment.articleId = id;
        comment.userId = user;
        comment.parentId = dto.parentId() == null ? 0 : dto.parentId();
        comment.replyToUserId = dto.replyToUserId();
        comment.content = Jsoup.parseBodyFragment(Jsoup.clean(dto.content(), Safelist.none())).text();
        if (comment.content.isBlank()) throw new BizException(ErrorCode.INVALID, "评论不能为空");
        if (comment.parentId != 0) {
            Comment parent = mapper.get(comment.parentId);
            if (parent == null || parent.articleId != id || parent.parentId != 0) throw new BizException(ErrorCode.INVALID);
            if (comment.replyToUserId == null) comment.replyToUserId = parent.userId;
            if (!mapper.participant(id, parent.id, comment.replyToUserId)) throw new BizException(ErrorCode.INVALID);
        } else if (comment.replyToUserId != null) {
            throw new BizException(ErrorCode.INVALID);
        }
        mapper.insert(comment);
        mapper.counts(id, 0, 0, 1);
        changed(id, 4);
        long recipient = comment.replyToUserId == null ? article.authorId : comment.replyToUserId;
        events.publishEvent(MqEvent.create("interaction.comment", id, recipient, 0));
        return view(mapper.get(comment.id), List.of());
    }

    @Transactional(rollbackFor=Exception.class)
    public void delete(long id, Principal actor) {
        Comment comment = mapper.get(id);
        if (comment == null) throw new BizException(ErrorCode.NOT_FOUND);
        if (!actor.admin() && actor.id() != comment.userId) throw new BizException(ErrorCode.FORBIDDEN);
        articles.published(comment.articleId, true);
        int removed = mapper.remove(comment.articleId, id);
        if (removed > 0) {
            mapper.counts(comment.articleId, 0, 0, -removed);
            changed(comment.articleId, -4 * removed);
        }
    }

    private void changed(long id, int points) {
        events.publishEvent(new com.techflow.module.article.ArticleCacheService.Changed(id));
        events.publishEvent(new com.techflow.module.article.ArticleTraffic.Points(id, points));
        events.publishEvent(MqEvent.create("behavior.score", id, 0, points));
    }

    private Reply view(Comment row, List<Reply> replies) {
        return new Reply(row.id, row.articleId, row.userId, row.nickname, row.parentId,
            row.replyToUserId, row.content, UserService.utc(row.createdAt), replies);
    }
}
