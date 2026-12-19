package com.techflow.common.api;

import org.slf4j.MDC;

public record Result<T>(int code, String message, T data, String requestId, long timestamp) {
    public static <T> Result<T> ok(T data) {
        return new Result<>(0, "ok", data, MDC.get("requestId"), System.currentTimeMillis());
    }

    public static Result<Void> error(ErrorCode error, String message) {
        return new Result<>(error.code, message, null, MDC.get("requestId"), System.currentTimeMillis());
    }
}
