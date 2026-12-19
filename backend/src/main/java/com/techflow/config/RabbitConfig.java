package com.techflow.config;

import java.util.*;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;

@Configuration
public class RabbitConfig {
    public static final String ARTICLE = "tf.article.exchange";
    public static final String CAMPAIGN = "tf.campaign.exchange";
    public static final String ES = "tf.queue.article.es";
    public static final String NOTIFY = "tf.queue.notify";
    public static final String REC = "tf.queue.rec";
    public static final String CLAIM = "tf.queue.campaign.claim";
    public static final String DLX = "tf.dlx.exchange";
    public static final String DLQ = "tf.queue.dlq";
    public static final List<Integer> DELAYS = List.of(1, 5, 15);

    @Bean
    Declarables topology() {
        var article = new TopicExchange(ARTICLE);
        var campaign = new DirectExchange(CAMPAIGN);
        var dead = new DirectExchange(DLX);
        var dlq = QueueBuilder.durable(DLQ).build();
        var declarations = new ArrayList<Declarable>(List.of(article, campaign, dead, dlq));
        for (String name : List.of(ES, NOTIFY, REC, CLAIM)) {
            String deadKey = "dlq." + name;
            var queue = QueueBuilder.durable(name).deadLetterExchange(DLX).deadLetterRoutingKey(deadKey).build();
            declarations.add(queue);
            declarations.add(BindingBuilder.bind(dlq).to(dead).with(deadKey));
            for (int delay : DELAYS) {
                declarations.add(QueueBuilder.durable(name + ".retry." + delay).ttl(delay * 1000)
                    .deadLetterExchange("").deadLetterRoutingKey(name).build());
            }
            if (CLAIM.equals(name)) {
                declarations.add(BindingBuilder.bind(queue).to(campaign).with("campaign.claim"));
            } else {
                var keys = switch (name) {
                    case NOTIFY -> List.of("article.published", "interaction.*");
                    case REC -> List.of("article.*", "behavior.*");
                    default -> List.of("article.*");
                };
                for (String key : keys) declarations.add(BindingBuilder.bind(queue).to(article).with(key));
            }
        }
        return new Declarables(declarations);
    }
}
