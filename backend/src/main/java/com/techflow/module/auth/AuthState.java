package com.techflow.module.auth;

import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.module.auth.JwtTokenProvider.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AuthState {
    private record Refresh(byte[] hash, Instant expiry) {}
    private record Access(long userId, Instant expiry) {}
    private final ConcurrentHashMap<Long, Refresh> refreshes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Access> accesses = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ArrayDeque<Long>> loginAttempts = new ConcurrentHashMap<>();

    public synchronized void issue(long userId, Token access, Token refresh) {
        refreshes.put(userId, new Refresh(hash(refresh.value()), refresh.expiresAt()));
        accesses.put(access.jti(), new Access(userId, access.expiresAt()));
    }

    public synchronized void rotate(long userId, String oldToken, Token access, Token refresh) {
        Refresh current = refreshes.get(userId);
        if (current == null || !current.expiry().isAfter(Instant.now())
                || !MessageDigest.isEqual(current.hash(), hash(oldToken))) {
            throw new BizException(ErrorCode.REFRESH);
        }
        issue(userId, access, refresh);
    }

    public boolean active(Parsed token) {
        Access access = accesses.get(token.jti());
        return access != null && access.userId() == token.userId() && access.expiry().isAfter(Instant.now());
    }

    public synchronized void logout(Parsed token) {
        accesses.remove(token.jti());
        refreshes.remove(token.userId());
    }

    public synchronized void revokeUser(long userId) {
        refreshes.remove(userId);
        accesses.values().removeIf(access -> access.userId() == userId);
    }

    public void checkLoginRate(String ip) {
        long now = System.currentTimeMillis();
        loginAttempts.compute(ip, (key, attempts) -> {
            if (attempts == null) attempts = new ArrayDeque<>();
            expireAttempts(attempts, now);
            if (attempts.size() >= 20) throw new BizException(ErrorCode.RATE_LIMIT);
            attempts.addLast(now);
            return attempts;
        });
    }

    @Scheduled(fixedDelay = 60_000)
    void purge() {
        Instant now = Instant.now();
        accesses.values().removeIf(access -> !access.expiry().isAfter(now));
        refreshes.values().removeIf(refresh -> !refresh.expiry().isAfter(now));
        long millis = System.currentTimeMillis();
        loginAttempts.keySet().forEach(ip -> loginAttempts.computeIfPresent(ip, (key, attempts) -> {
            expireAttempts(attempts, millis);
            return attempts.isEmpty() ? null : attempts;
        }));
    }

    private void expireAttempts(ArrayDeque<Long> attempts, long now) {
        while (!attempts.isEmpty() && attempts.getFirst() <= now - 60_000) attempts.removeFirst();
    }

    private byte[] hash(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
