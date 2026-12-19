package com.techflow.common.aspect;

import com.techflow.common.annotation.RateLimit;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.common.util.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.aspectj.lang.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class RateLimitAspect {
    private final StringRedisTemplate redis;
    private final HttpServletRequest request;
    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>();

    public RateLimitAspect(StringRedisTemplate redis, HttpServletRequest request) {
        this.redis = redis;
        this.request = request;
        script.setLocation(new ClassPathResource("lua/sliding_window_rate_limit.lua"));
        script.setResultType(Long.class);
    }

    @Before("@annotation(limit)")
    public void check(RateLimit limit) {
        String identifier = "ip".equals(limit.key()) ? request.getRemoteAddr()
            : Long.toString(SecurityUtils.current().id());
        String key = "tf:ratelimit:" + limit.key() + ":" + identifier;
        Long allowed = redis.execute(script, List.of(key), Long.toString(System.currentTimeMillis()),
            Long.toString(limit.windowSeconds() * 1000L), Integer.toString(limit.limit()), UUID.randomUUID().toString());
        if (!Long.valueOf(1).equals(allowed)) throw new BizException(ErrorCode.RATE_LIMIT);
    }
}
