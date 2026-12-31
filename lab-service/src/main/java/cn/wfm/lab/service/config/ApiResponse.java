package cn.wfm.lab.service.config;

import lombok.Builder;

/**
 * 统一响应体：{"code":0,"msg":"ok","data":{...}}。
 * 业务码 0 表示成功；非 0 表示失败（HTTP 状态码仍保留语义，如 400/404/429/500）。
 */
@Builder
public record ApiResponse<T>(int code, String msg, T data) {

    public static final int CODE_OK = 0;
    public static final int CODE_BAD_REQUEST = 40000;
    public static final int CODE_NOT_FOUND = 40400;
    public static final int CODE_METHOD_NOT_ALLOWED = 40500;
    public static final int CODE_NOT_ACCEPTABLE = 40600;
    public static final int CODE_UNSUPPORTED_MEDIA_TYPE = 41500;
    public static final int CODE_TOO_MANY_REQUESTS = 42900;
    public static final int CODE_INTERNAL_ERROR = 50000;
    /** 调用下游服务失败（Feign fallback 降级） */
    public static final int CODE_DEPENDENCY_FALLBACK = 50300;

    public static <T> ApiResponse<T> ok(T data) {
        return ApiResponse.<T>builder().code(CODE_OK).msg("ok").data(data).build();
    }

    public static <T> ApiResponse<T> error(int code, String msg, T data) {
        return ApiResponse.<T>builder().code(code).msg(msg).data(data).build();
    }

    public static <T> ApiResponse<T> error(int code, String msg) {
        return ApiResponse.<T>builder().code(code).msg(msg).build();
    }
}
