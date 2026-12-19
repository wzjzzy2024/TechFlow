package com.techflow.module.mq;

import java.util.UUID;
import org.slf4j.MDC;

public record MqEvent(String msgId, String requestId, String type, long refId, long userId, int points) {
    public static MqEvent create(String type, long refId, long userId, int points) {
        String requestId = MDC.get("requestId");
        if (requestId == null) requestId = "req_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return new MqEvent(UUID.randomUUID().toString(), requestId, type, refId, userId, points);
    }
}
