package cn.wfm.lab.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** provider 统一错误响应：{code, msg, data:null}。 */
@RestControllerAdvice
public class ProviderExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProviderExceptionHandler.class);

    @ExceptionHandler({
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiResponse<Void>> badRequest(Exception e) {
        return body(HttpStatus.BAD_REQUEST, ApiResponse.CODE_BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> missingPath(Exception e) {
        return body(HttpStatus.NOT_FOUND, ApiResponse.CODE_NOT_FOUND, "接口不存在: " + e.getMessage());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> methodNotAllowed(
            HttpRequestMethodNotSupportedException e) {
        return body(
                HttpStatus.METHOD_NOT_ALLOWED,
                ApiResponse.CODE_METHOD_NOT_ALLOWED,
                "不支持的请求方法: " + e.getMethod());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> unsupportedMediaType(
            HttpMediaTypeNotSupportedException e) {
        return body(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ApiResponse.CODE_UNSUPPORTED_MEDIA_TYPE,
                "不支持的 Content-Type: " + e.getContentType());
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiResponse<Void>> notAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        ApiResponse.error(
                                ApiResponse.CODE_NOT_ACCEPTABLE,
                                "无法生成客户端可接受的响应类型: " + e.getSupportedMediaTypes()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> internal(Exception e) {
        log.error("provider 接口异常", e);
        return body(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ApiResponse.CODE_INTERNAL_ERROR,
                e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    private ResponseEntity<ApiResponse<Void>> body(HttpStatus status, int code, String msg) {
        return ResponseEntity.status(status).body(ApiResponse.error(code, msg));
    }
}
