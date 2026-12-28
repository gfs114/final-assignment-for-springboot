package com.example.backend.exception;

import com.example.backend.common.JsonResult;
import com.example.backend.common.ResultCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全局异常处理器：将参数校验、业务异常、唯一约束冲突等统一封装为 JsonResult 响应体。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // 鉴权与认证异常原样抛回给 Spring Security，交由 AccessDeniedHandlerImpl 与 JwtAuthenticationEntryPoint 输出 403/401
    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public void handleAccessDeniedException(AccessDeniedException ex) {
        throw ex;
    }

    @ExceptionHandler(AuthenticationException.class)
    public void handleAuthenticationException(AuthenticationException ex) {
        throw ex;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public JsonResult<Void> handleResourceNotFoundException(ResourceNotFoundException ex) {
        String message = ex.getMessage() != null ? ex.getMessage() : ResultCode.NOT_FOUND.getMessage();
        return JsonResult.failed(ResultCode.NOT_FOUND.getCode(), message);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<JsonResult<Void>> handleBusinessException(BusinessException ex) {
        int code = ex.getErrorCode();
        // 业务码可能超出 HTTP 状态码范围，无法映射为错误状态时统一返回 400。
        HttpStatus status = HttpStatus.resolve(code);
        if (status == null || !status.isError()) {
            status = HttpStatus.BAD_REQUEST;
            code = ResultCode.BAD_REQUEST.getCode();
        }
        return ResponseEntity.status(status).body(JsonResult.failed(code, ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Map<String, String>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        String firstMessage = ResultCode.BAD_REQUEST.getMessage();
        // 每个字段只保留第一条错误，响应消息同时提供一条可直接展示的提示。
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            String msg = fieldError.isBindingFailure() ? "请求参数格式错误" : fieldError.getDefaultMessage();
            errors.putIfAbsent(fieldError.getField(), msg);
            if (ResultCode.BAD_REQUEST.getMessage().equals(firstMessage) && msg != null && !msg.isBlank()) {
                firstMessage = msg;
            }
        }
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), firstMessage, errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Map<String, String>> handleConstraintViolationException(ConstraintViolationException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        String firstMessage = ResultCode.BAD_REQUEST.getMessage();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String key = violation.getPropertyPath().toString();
            String msg = violation.getMessage();
            errors.putIfAbsent(key, msg);
            if (ResultCode.BAD_REQUEST.getMessage().equals(firstMessage) && msg != null && !msg.isBlank()) {
                firstMessage = msg;
            }
        }
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), firstMessage, errors);
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Void> handleBadRequestException(Exception ex) {
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), "请求参数格式错误");
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<JsonResult<Void>> handleMethodValidation(HandlerMethodValidationException ex) {
        // 返回值校验失败属于服务端错误，不能归为客户端传参错误。
        if (ex.isForReturnValue()) {
            log.error("接口返回值校验失败", ex);
            return ResponseEntity.internalServerError().body(JsonResult.failed(ResultCode.INTERNAL_SERVER_ERROR));
        }
        return ResponseEntity.badRequest().body(JsonResult.failed(400, "请求参数校验失败"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Void> handleMissingPart(MissingServletRequestPartException ex) {
        return JsonResult.failed(400, "缺少上传文件");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<JsonResult<Void>> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(ex.getStatusCode()).headers(ex.getHeaders())
                .body(JsonResult.failed(ResultCode.METHOD_NOT_ALLOWED));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<JsonResult<Void>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(ex.getStatusCode()).headers(ex.getHeaders())
                .body(JsonResult.failed(ResultCode.UNSUPPORTED_MEDIA_TYPE));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public JsonResult<Void> handleMissingResource(NoResourceFoundException ex) {
        return JsonResult.failed(ResultCode.NOT_FOUND);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Void> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex) {
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), "上传文件大小不能超过 10MB");
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public JsonResult<Void> handleLockConflict() {
        return JsonResult.failed(409, "数据正在被其他操作修改，请刷新后重试");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Void> handleDuplicateKeyException(DuplicateKeyException ex) {
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), "数据唯一键冲突，可能与已有或已删除记录重复");
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public JsonResult<Void> handleGlobalException(Exception ex) {
        log.error("服务器未预期异常", ex);
        return JsonResult.failed(ResultCode.INTERNAL_SERVER_ERROR.getCode(), ResultCode.INTERNAL_SERVER_ERROR.getMessage());
    }

}
