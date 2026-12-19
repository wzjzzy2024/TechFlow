package com.techflow.module.auth;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.auth.JwtTokenProvider.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.HexFormat;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class AuthState {
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> ISSUE = new DefaultRedisScript<>("""
        if ARGV[1] ~= '' and redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
        redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
        redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', ARGV[4])
        redis.call('ZADD', KEYS[2], ARGV[5], ARGV[6])
        redis.call('PEXPIREAT', KEYS[2], redis.call('ZREVRANGE', KEYS[2], 0, 0, 'WITHSCORES')[2])
        return 1
        """, Long.class);
    private static final DefaultRedisScript<Long> LOGOUT = new DefaultRedisScript<>("""
        redis.call('SET', KEYS[3], '1', 'PX', ARGV[1])
        redis.call('ZREM', KEYS[2], ARGV[2])
        return redis.call('DEL', KEYS[1])
        """, Long.class);

    public AuthState(StringRedisTemplate redis) { this.redis = redis; }

    private String refreshKey(long id) { return "tf:auth:refresh:" + id; }
    private String accessKey(long id) { return "tf:auth:access:" + id; }

    public void issue(long id, Token access, Token refresh) {
        save(id, "", access, refresh);
    }

    public void rotate(long id, String previous, Token access, Token refresh) {
        save(id, hash(previous), access, refresh);
    }

    private void save(long id, String expected, Token access, Token refresh) {
        Long result = redis.execute(ISSUE, List.of(refreshKey(id), accessKey(id)), expected, hash(refresh.value()),
            ttl(refresh.expiresAt()), Long.toString(System.currentTimeMillis()),
            Long.toString(access.expiresAt().toEpochMilli()), access.jti());
        if (!Long.valueOf(1).equals(result)) throw new BizException(ErrorCode.REFRESH);
    }

    public boolean active(Parsed token) {
        return !redis.hasKey("tf:auth:blacklist:" + token.jti())
            && redis.opsForZSet().score(accessKey(token.userId()), token.jti()) != null;
    }

    public void logout(Parsed token) {
        redis.execute(LOGOUT, List.of(refreshKey(token.userId()), accessKey(token.userId()),
            "tf:auth:blacklist:" + token.jti()), ttl(token.expiresAt()), token.jti());
    }

    public void revokeUser(long id) {
        redis.delete(List.of(refreshKey(id), accessKey(id)));
    }

    private String ttl(Instant expires) {
        return Long.toString(Math.max(1, Duration.between(Instant.now(), expires).toMillis()));
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
