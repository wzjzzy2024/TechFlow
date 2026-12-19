package com.techflow.config;

import com.techflow.common.util.SecurityUtils.Principal;
import com.techflow.module.auth.*;
import com.techflow.module.user.*;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;

public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtTokenProvider jwt;
    private final AuthState state;
    private final UserMapper users;
    private final HandlerExceptionResolver resolver;

    public JwtAuthFilter(JwtTokenProvider jwt, AuthState state, UserMapper users, HandlerExceptionResolver resolver) {
        this.jwt = jwt;
        this.state = state;
        this.users = users;
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String header = request.getHeader("Authorization");
        String path = request.getServletPath();
        boolean publicAuth = List.of("/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh").contains(path);
        if (!publicAuth && header != null && header.startsWith("Bearer ")) {
            var token = parse(header.substring(7));
            if (token != null) {
                SysUser user;
                try {
                    user = state.active(token) ? users.selectById(token.userId()) : null;
                } catch (org.springframework.dao.DataAccessException e) {
                    resolver.resolveException(request, response, null, e);
                    return;
                }
                if (user != null && user.status == 1) {
                    var principal = new Principal(user.id, "ADMIN".equals(user.role), token);
                    var auth = new UsernamePasswordAuthenticationToken(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.role)));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            }
            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                resolver.resolveException(request, response, null, new BizException(ErrorCode.UNAUTHORIZED));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private JwtTokenProvider.Parsed parse(String value) {
        try {
            return jwt.parse(value, "access");
        } catch (JwtException | IllegalArgumentException e) {
            logger.debug("Rejected invalid access token");
            return null;
        }
    }
}
