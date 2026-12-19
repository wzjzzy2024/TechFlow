package com.techflow.common.exception;

import com.techflow.common.api.ErrorCode;

public class BizException extends RuntimeException {
    public final ErrorCode error;

    public BizException(ErrorCode error) {
        this(error, error.message);
    }

    public BizException(ErrorCode error, String message) {
        super(message);
        this.error = error;
    }
}
