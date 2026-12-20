package com.techflow.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techflow.common.api.*;
import com.techflow.module.auth.*;
import com.techflow.module.user.UserMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
public class SecurityConfig {
    @Bean
    BCryptPasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    SecurityFilterChain security(HttpSecurity http, JwtTokenProvider jwt, AuthState state, UserMapper users,
            ObjectMapper json, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
        var jwtFilter = new JwtAuthFilter(jwt, state, users, resolver);
        return http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(AbstractHttpConfigurer::disable)
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, e) -> write(res, json, ErrorCode.UNAUTHORIZED))
                .accessDeniedHandler((req, res, e) -> write(res, json, ErrorCode.FORBIDDEN)))
            .authorizeHttpRequests(routes -> routes
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/campaigns/my-claims").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/search/articles", "/api/v1/recommendations/articles").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/campaigns", "/api/v1/campaigns/{id}").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/categories", "/api/v1/articles",
                    "/api/v1/articles/{id}", "/api/v1/articles/{id}/comments").permitAll()
                .anyRequest().authenticated())
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
            .build();
    }

    private static void write(HttpServletResponse response, ObjectMapper json, ErrorCode code) throws IOException {
        response.setStatus(code.status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), Result.error(code, code.message));
    }
}
