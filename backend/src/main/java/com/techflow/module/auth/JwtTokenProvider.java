package com.techflow.module.auth;

import com.techflow.module.user.SysUser;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JwtTokenProvider {
    private final SecretKey key;
    private final long accessTtl;
    private final long refreshTtl;

    public JwtTokenProvider(@Value("${techflow.jwt.secret}") String secret,
            @Value("${techflow.jwt.access-ttl-seconds}") long accessTtl,
            @Value("${techflow.jwt.refresh-ttl-seconds}") long refreshTtl) {
        if (secret.startsWith("replace_with_") || accessTtl < 1 || refreshTtl < 1) {
            throw new IllegalArgumentException("JWT configuration requires a random secret and positive lifetimes");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public record Token(String value, String jti, Instant expiresAt) {}
    public record Parsed(long userId, String jti, Instant expiresAt) {}

    public Token issue(SysUser user, String type) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds("access".equals(type) ? accessTtl : refreshTtl);
        String jti = UUID.randomUUID().toString();
        String value = Jwts.builder().subject(user.id.toString()).id(jti)
            .claim("username", user.username).claim("role", user.role).claim("typ", type)
            .issuedAt(Date.from(now)).expiration(Date.from(expiry)).signWith(key).compact();
        return new Token(value, jti, expiry);
    }

    public Parsed parse(String token, String type) {
        Claims claims = Jwts.parser().verifyWith(key).require("typ", type).build().parseSignedClaims(token).getPayload();
        return new Parsed(Long.parseLong(claims.getSubject()), claims.getId(), claims.getExpiration().toInstant());
    }

    public long accessTtl() { return accessTtl; }
}
