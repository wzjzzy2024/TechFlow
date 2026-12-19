package com.techflow.common.util;

import com.techflow.module.auth.JwtTokenProvider.Parsed;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {
    private SecurityUtils() {}

    public record Principal(long id, boolean admin, Parsed token) {}

    public static long getCurrentUserId() {
        Principal principal = current();
        if (principal == null) throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("登录已过期");
        return principal.id();
    }

    public static Principal current() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof Principal principal ? principal : null;
    }
}
