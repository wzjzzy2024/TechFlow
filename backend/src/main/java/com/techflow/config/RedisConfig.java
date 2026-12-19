package com.techflow.config;

import com.techflow.module.article.ArticleCacheService;
import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.*;
import org.springframework.scheduling.annotation.EnableAsync;

@Configuration
@EnableAsync
public class RedisConfig {
    @Bean
    RedisMessageListenerContainer cacheListener(RedisConnectionFactory factory, ArticleCacheService articles) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener((message, pattern) -> articles.invalidate(
            Long.parseLong(new String(message.getBody(), StandardCharsets.UTF_8))),
            new ChannelTopic(ArticleCacheService.CHANNEL));
        return container;
    }
}
