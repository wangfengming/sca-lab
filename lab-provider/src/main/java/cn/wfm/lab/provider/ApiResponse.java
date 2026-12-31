package cn.wfm.lab.provider;

import lombok.Builder;

/** lab-provider 统一响应体：code=0 成功，非 0 失败。 */
@Builder
public record ApiResponse<T>(int code, String msg, T data) {

    public static final int CODE_OK = 0;
    public static final int CODE_BAD_REQUEST = 40000;
    public static final int CODE_NOT_FOUND = 40400;
    public static final int CODE_METHOD_NOT_ALLOWED = 40500;
    public static final int CODE_NOT_ACCEPTABLE = 40600;
    public static final int CODE_UNSUPPORTED_MEDIA_TYPE = 41500;
    public static final int CODE_INTERNAL_ERROR = 50000;

    public static <T> ApiResponse<T> ok(T data) {
        return ApiResponse.<T>builder().code(CODE_OK).msg("ok").data(data).build();
    }

    public static <T> ApiResponse<T> error(int code, String msg) {
        return ApiResponse.<T>builder().code(code).msg(msg).build();
    }
}
