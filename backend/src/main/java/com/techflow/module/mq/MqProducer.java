package com.techflow.module.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techflow.common.api.ErrorCode;
import com.techflow.common.exception.BizException;
import com.techflow.config.RabbitConfig;
import java.util.concurrent.TimeUnit;
import org.slf4j.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class MqProducer {
    public static class Undelivered extends BizException {
        Undelivered() { super(ErrorCode.INTERNAL, "消息未送达"); }
    }

    private static final Logger log = LoggerFactory.getLogger(MqProducer.class);
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public MqProducer(RabbitTemplate rabbit, ObjectMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    @Async
    @TransactionalEventListener
    public void afterCommit(MqEvent event) {
        try (var ignored = MDC.putCloseable("requestId", event.requestId())) {
            publish(event);
        }
    }

    public void publish(MqEvent event) {
        String exchange = event.type().equals("campaign.claim") ? RabbitConfig.CAMPAIGN : RabbitConfig.ARTICLE;
        send(exchange, event.type(), event, 0);
    }

    public void retry(String queue, MqEvent event, int attempt) {
        send("", queue + ".retry." + RabbitConfig.DELAYS.get(attempt), event, attempt + 1);
    }

    private void send(String exchange, String route, MqEvent event, int attempt) {
        try {
            var correlation = new CorrelationData();
            Message message = MessageBuilder.withBody(json.writeValueAsBytes(event))
                .setMessageId(event.msgId()).setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT).setHeader("attempt", attempt).build();
            rabbit.send(exchange, route, message, correlation);
            var confirm = correlation.getFuture().get(10, TimeUnit.SECONDS);
            if (correlation.getReturned() != null) {
                log.error("MQ unroutable route={} msgId={} refId={}", route, event.msgId(), event.refId());
                throw new Undelivered();
            }
            if (!confirm.isAck()) throw new IllegalStateException("Publisher NACK: " + confirm.getReason());
            log.info("MQ confirmed route={} msgId={} refId={} attempt={}", route, event.msgId(), event.refId(), attempt);
        } catch (Undelivered e) {
            throw e;
        } catch (AmqpConnectException | com.fasterxml.jackson.core.JsonProcessingException e) {
            log.error("MQ unavailable route={} msgId={} refId={}", route, event.msgId(), event.refId(), e);
            throw new Undelivered();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.error("MQ publish failed route={} msgId={} refId={}", route, event.msgId(), event.refId(), e);
            throw new BizException(ErrorCode.INTERNAL, "消息投递失败");
        }
    }
}
