package com.techflow.common.api;

public enum ErrorCode {
    INVALID(400,40001,"参数校验失败"), FILE(400,40002,"不支持的文件"),
    UNAUTHORIZED(401,40101,"未登录或登录已过期"), REFRESH(401,40102,"刷新凭证无效"),
    FORBIDDEN(403,40301,"无操作权限"), NOT_FOUND(404,40401,"资源不存在"),
    ACCOUNT_EXISTS(409,40901,"用户名或邮箱已存在"), DUPLICATE(409,40902,"重复操作"),
    SOLD_OUT(409,40903,"名额已抢光"), RATE_LIMIT(429,42901,"请求过于频繁"),
    INTERNAL(500,50001,"服务端内部错误"), AI_UNAVAILABLE(503,50301,"下游服务暂时不可用");

    public final int status;
    public final int code;
    public final String message;

    ErrorCode(int status, int code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }
}
