package cn.wfm.lab.service.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 统一错误响应：body 为 {code, msg, data:null}，HTTP 状态码保留语义。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({
        IllegalArgumentException.class,
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiResponse<Object>> badRequest(Exception e) {
        return body(HttpStatus.BAD_REQUEST, ApiResponse.CODE_BAD_REQUEST, e.getMessage());
    }

    /** 请求体不是合法 JSON：客户端错误，不应该按 500 处理 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> unreadableBody(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMostSpecificCause().getMessage());
        return body(
                HttpStatus.BAD_REQUEST, ApiResponse.CODE_BAD_REQUEST, "请求体格式不正确（JSON 语法或字段类型有误）");
    }

    /** 路径不存在：Spring 6.1+ 对无 handler 的请求抛 NoResourceFoundException，不应落入兜底 500 */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Object>> notFound(Exception e) {
        return body(HttpStatus.NOT_FOUND, ApiResponse.CODE_NOT_FOUND, "接口不存在: " + e.getMessage());
    }

    /** 路径存在但方法不对（例如对 GET 接口发 POST）：405 而不是 500 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> methodNotAllowed(
            HttpRequestMethodNotSupportedException e) {
        return body(
                HttpStatus.METHOD_NOT_ALLOWED,
                ApiResponse.CODE_METHOD_NOT_ALLOWED,
                "不支持的请求方法: " + e.getMethod());
    }

    /** Content-Type 不被接口接受（例如向 JSON 接口发 text/plain）：415 而不是 500 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Object>> unsupportedMediaType(
            HttpMediaTypeNotSupportedException e) {
        return body(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ApiResponse.CODE_UNSUPPORTED_MEDIA_TYPE,
                "不支持的 Content-Type: " + e.getContentType());
    }

    /** Accept 头无法满足（例如客户端只要 text/plain，接口只返回 JSON）：406 而不是 500 */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiResponse<Object>> notAcceptable(
            HttpMediaTypeNotAcceptableException e) {
        // 客户端 Accept 不接受 JSON 时，显式指定 JSON 才能把统一响应体写出去
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        ApiResponse.error(
                                ApiResponse.CODE_NOT_ACCEPTABLE,
                                "无法生成客户端可接受的响应类型: " + e.getSupportedMediaTypes()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> internal(Exception e) {
        log.error("接口异常", e);
        return body(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ApiResponse.CODE_INTERNAL_ERROR,
                e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    private ResponseEntity<ApiResponse<Object>> body(HttpStatus status, int code, String msg) {
        return ResponseEntity.status(status).body(ApiResponse.error(code, msg));
    }
}
