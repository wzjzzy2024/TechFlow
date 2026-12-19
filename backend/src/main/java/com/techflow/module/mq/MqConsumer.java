package com.techflow.module.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.techflow.module.search.EsSearchImpl;
import static com.techflow.config.RabbitConfig.*;
import java.io.IOException;
import org.slf4j.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class MqConsumer {
    private static final Logger log = LoggerFactory.getLogger(MqConsumer.class);
    private final MqHandler handler;
    private final MqConsumeLogMapper logs;
    private final MqProducer producer;
    private final ObjectMapper json;
    private final EsSearchImpl es;

    public MqConsumer(MqHandler handler, MqConsumeLogMapper logs, MqProducer producer,
                      ObjectMapper json, EsSearchImpl es) {
        this.handler = handler;
        this.logs = logs;
        this.producer = producer;
        this.json = json;
        this.es = es;
    }

    @RabbitListener(queues={ES, NOTIFY, CLAIM, REC})
    public void receive(Message message, Channel channel) throws IOException {
        var properties = message.getMessageProperties();
        long tag = properties.getDeliveryTag();
        String queue = properties.getConsumerQueue();
        MqEvent event = null;
        try {
            event = json.readValue(message.getBody(), MqEvent.class);
            MDC.put("requestId", event.requestId());
            if (event.msgId() == null || !event.msgId().equals(properties.getMessageId())) {
                event = null;
                throw new IllegalArgumentException("Missing or inconsistent message ID");
            }
            if (ES.equals(queue) && !logs.processed(event.msgId(), MqHandler.group(ES))) {
                es.sync(event.refId());
            }
            handler.apply(queue, event);
        } catch (Exception failure) {
            int attempt = properties.getHeaders().get("attempt") instanceof Number n ? n.intValue() : 0;
            if (event != null && attempt >= 0 && attempt < DELAYS.size()) {
                log.error("MQ retry queue={} msgId={} delay={}s", queue, event.msgId(), DELAYS.get(attempt), failure);
                try {
                    producer.retry(queue, event, attempt);
                } catch (RuntimeException publishFailure) {
                    log.error("Retry publish failed, retaining original delivery", publishFailure);
                    channel.basicNack(tag, false, true);
                    return;
                }
            } else {
                log.error("MQ DLQ queue={} msgId={} refId={}", queue, properties.getMessageId(),
                    event == null ? null : event.refId(), failure);
                channel.basicNack(tag, false, false);
                return;
            }
        } finally {
            MDC.clear();
        }
        channel.basicAck(tag, false);
    }
}
