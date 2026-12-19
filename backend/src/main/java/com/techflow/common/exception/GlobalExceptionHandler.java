package com.techflow.common.exception;

import com.techflow.common.api.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<Result<Void>> tooLarge() {
        return response(ErrorCode.FILE, "文档大小超过限制");
    }

    @ExceptionHandler(BizException.class)
    ResponseEntity<Result<Void>> business(BizException e) {
        return response(e.error, e.getMessage());
    }

    @ExceptionHandler(BindException.class)
    ResponseEntity<Result<Void>> validation(BindException e) {
        String fields = e.getFieldErrors().stream()
            .map(error -> error.getField() + " " + error.getDefaultMessage())
            .collect(Collectors.joining("；"));
        return response(ErrorCode.INVALID, fields);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Result<Void>> invalid() { return response(ErrorCode.INVALID, ErrorCode.INVALID.message); }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Result<Void>> forbidden() { return response(ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN.message); }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Result<Void>> unauthorized() { return response(ErrorCode.UNAUTHORIZED, ErrorCode.UNAUTHORIZED.message); }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Result<Void>> duplicate() { return response(ErrorCode.DUPLICATE, ErrorCode.DUPLICATE.message); }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Result<Void>> unexpected(Exception e) {
        if (e instanceof ErrorResponse error) {
            int status = error.getStatusCode().value();
            ErrorCode code = status == 404 ? ErrorCode.NOT_FOUND : ErrorCode.INVALID;
            if (status < 500) return ResponseEntity.status(status).body(Result.error(code, code.message));
        }
        log.error("Unhandled request failure", e);
        return response(ErrorCode.INTERNAL, ErrorCode.INTERNAL.message);
    }

    private ResponseEntity<Result<Void>> response(ErrorCode error, String message) {
        return ResponseEntity.status(error.status).body(Result.error(error, message));
    }
}
