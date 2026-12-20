package com.techflow.module.admin;

import com.techflow.config.RabbitConfig;
import com.techflow.module.behavior.BehaviorMapper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

@Service
public class OverviewService {
    public record Metrics(long users, long articles, long todayCalls, long dlq) {}
    private final BehaviorMapper mapper;
    private final RabbitTemplate rabbit;

    public OverviewService(BehaviorMapper mapper, RabbitTemplate rabbit) {
        this.mapper = mapper;
        this.rabbit = rabbit;
    }

    public Metrics overview() {
        Long count = rabbit.execute(channel -> channel.messageCount(RabbitConfig.DLQ));
        return new Metrics(mapper.users(), mapper.articles(), mapper.calls(), count);
    }
}
