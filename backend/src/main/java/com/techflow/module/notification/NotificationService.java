package com.techflow.module.notification;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.module.user.UserService;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    private final NotificationMapper mapper;

    public NotificationService(NotificationMapper mapper) { this.mapper = mapper; }

    public record Notice(long id, String type, String title, String content, Long refId, int isRead, Instant createdAt) {}
    public record Unread(long unreadCount) {}

    public PageResult<Notice> list(long user, Integer state, int page, int size) {
        long offset = PageResult.offset(page, size);
        if (state != null && state != 0 && state != 1) throw new BizException(ErrorCode.INVALID);
        var items = mapper.list(user, state, offset, size).stream().map(row ->
            new Notice(row.id(), row.type(), row.title(), row.content(), row.refId(),
                row.isRead(), UserService.utc(row.createdAt()))).toList();
        return PageResult.of(items, page, size, mapper.count(user, state));
    }

    public Unread unread(long user) { return new Unread(mapper.count(user, 0)); }

    public void read(long user, long id) {
        if (mapper.read(user, id) == 0) throw new BizException(ErrorCode.NOT_FOUND);
    }

    public void readAll(long user) { mapper.readAll(user); }
}
