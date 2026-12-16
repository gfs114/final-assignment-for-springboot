package com.example.backend.exception;

import com.example.backend.common.JsonResult;
import com.example.backend.common.ResultCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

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
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            String msg = fieldError.getDefaultMessage();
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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public JsonResult<Void> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex) {
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), "上传文件大小不能超过 10MB");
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
