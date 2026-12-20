package com.techflow.module.user;

import com.techflow.common.api.*;
import com.techflow.common.exception.BizException;
import com.techflow.module.auth.AuthState;
import com.techflow.module.ai.AiMapper;
import java.util.List;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.stereotype.Service;

@Service
public class UserService {
    private final UserMapper users;
    private final AuthState state;

    private final AiMapper activity;

    public record Link(long id, String title, int status) {}
    public record Study(long articleId, String title, String actionType, int durationSec, Instant createdAt) {}
    public record Library(List<Link> articles, List<Link> favorites, List<Study> history) {}

    public Library library(long user) {
        var history = activity.history(user,30,20).stream().map(row -> new Study(row.articleId(),
            row.title(),row.actionType(),row.durationSec(),utc(row.createdAt()))).toList();
        return new Library(users.authored(user), users.favorites(user), history);
    }

    public UserService(UserMapper users, AuthState state, AiMapper activity) {
        this.activity = activity;
        this.users = users;
        this.state = state;
    }

    public record Identity(long id, String username, String nickname, String avatarUrl, String role) {
        public static Identity from(SysUser user) {
            return new Identity(user.id, user.username, user.nickname, user.avatarUrl, user.role);
        }
    }
    public record Profile(long id, String username, String email, String nickname, String avatarUrl,
                          String bio, String role, int status, Instant createdAt) {}
    public record Update(@NotBlank @Size(max=64) String nickname, @Size(max=255) String avatarUrl,
                         @Size(max=255) String bio) {}
    public record Status(@NotNull @Min(0) @Max(1) Integer status) {}

    public Profile get(long id) {
        SysUser user = users.selectById(id);
        if (user == null) throw new BizException(ErrorCode.NOT_FOUND);
        return profile(user);
    }

    public Profile update(long id, Update update) {
        if (update.avatarUrl() != null && !update.avatarUrl().isBlank()
                && !update.avatarUrl().matches("(?i)https?://[^\\s]+")) {
            throw new BizException(ErrorCode.INVALID, "avatarUrl 必须使用 HTTP 或 HTTPS");
        }
        users.profile(id, update.nickname(), update.avatarUrl(), update.bio());
        return get(id);
    }

    public PageResult<Profile> list(int page, int size) {
        long offset = PageResult.offset(page, size);
        return PageResult.of(users.list(offset, size).stream().map(this::profile).toList(),
            page, size, users.countActiveRows());
    }

    public Profile status(long id, int status, long actor) {
        if (id == actor && status == 0) throw new BizException(ErrorCode.FORBIDDEN);
        users.status(id, status);
        if (status == 0) state.revokeUser(id);
        return get(id);
    }

    private Profile profile(SysUser user) {
        return new Profile(user.id, user.username, user.email, user.nickname, user.avatarUrl, user.bio,
            user.role, user.status, utc(user.createdAt));
    }

    public static Instant utc(LocalDateTime value) {
        return value == null ? null : value.atZone(ZoneId.of("Asia/Shanghai")).toInstant();
    }
}
