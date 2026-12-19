package com.techflow.module.auth;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.user.*;
import com.techflow.module.user.UserService.Identity;
import io.jsonwebtoken.JwtException;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private final UserMapper users;
    private final BCryptPasswordEncoder encoder;
    private final JwtTokenProvider jwt;
    private final AuthState state;
    private final String dummyHash;

    public AuthService(UserMapper users, BCryptPasswordEncoder encoder, JwtTokenProvider jwt, AuthState state) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.state = state;
        this.dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());
    }

    public record Register(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,32}") String username,
                           @NotBlank @Email @Size(max=128) String email,
                           @NotBlank @Size(min=8, max=72) String password,
                           @NotBlank @Size(max=64) String nickname) {}
    public record Registration(long userId, String username, String nickname, String role) {}
    public record Login(@NotBlank @Size(max=128) String account, @NotBlank @Size(max=72) String password) {}
    public record Refresh(@NotBlank @Size(max=4096) String refreshToken) {}
    public record Tokens(String accessToken, String refreshToken, long expiresIn) {}
    public record LoginResult(String accessToken, String refreshToken, long expiresIn, Identity user) {}

    public Registration register(Register dto) {
        SysUser user = new SysUser();
        user.username = dto.username();
        user.email = dto.email();
        user.passwordHash = encoder.encode(validatePassword(dto.password()));
        user.nickname = dto.nickname();
        user.role = "USER";
        try {
            users.insert(user);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.ACCOUNT_EXISTS);
        }
        return new Registration(user.id, user.username, user.nickname, user.role);
    }

    public LoginResult login(Login dto, String ip) {
        state.checkLoginRate(ip);
        SysUser user = users.findAccount(dto.account());
        boolean matches = encoder.matches(validatePassword(dto.password()), user == null ? dummyHash : user.passwordHash);
        if (!matches || user == null || user.status != 1) throw new BizException(ErrorCode.UNAUTHORIZED);
        Tokens tokens = issue(user, null);
        return new LoginResult(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(), Identity.from(user));
    }

    public Tokens refresh(String value) {
        final long userId;
        try {
            userId = jwt.parse(value, "refresh").userId();
        } catch (JwtException | IllegalArgumentException e) {
            throw new BizException(ErrorCode.REFRESH);
        }
        SysUser user = users.selectById(userId);
        if (user == null || user.status != 1) throw new BizException(ErrorCode.REFRESH);
        return issue(user, value);
    }

    public void logout(JwtTokenProvider.Parsed token) {
        state.logout(token);
    }

    private Tokens issue(SysUser user, String previousRefresh) {
        var access = jwt.issue(user, "access");
        var refresh = jwt.issue(user, "refresh");
        if (previousRefresh == null) state.issue(user.id, access, refresh);
        else state.rotate(user.id, previousRefresh, access, refresh);
        return new Tokens(access.value(), refresh.value(), jwt.accessTtl());
    }

    public static String validatePassword(String value) {
        if (value.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BizException(ErrorCode.INVALID, "password 最多支持 72 字节");
        }
        return value;
    }
}
