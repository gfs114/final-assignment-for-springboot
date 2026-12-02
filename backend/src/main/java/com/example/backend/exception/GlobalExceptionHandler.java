package com.example.backend.exception;

import com.example.backend.common.JsonResult;
import com.example.backend.common.ResultCode;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public JsonResult<String> handleResourceNotFoundException(ResourceNotFoundException ex) {
        return JsonResult.failed(ResultCode.NOT_FOUND.getCode(), "找不到对应的资源", ex.toString());
    }

    @ExceptionHandler(BusinessException.class)
    public JsonResult<String> handleBusinessException(BusinessException ex) {
        return JsonResult.failed(ResultCode.INTERNAL_SERVER_ERROR.getCode(), "业务异常", ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public JsonResult<Map<String, String>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getAllErrors().forEach((error) -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.put(fieldName, errorMessage);
        });
        return JsonResult.failed(ResultCode.BAD_REQUEST.getCode(), "参数错误", errors);
    }

    @ExceptionHandler(Exception.class)
    public JsonResult<String> handleGlobalException(Exception ex) {
        return JsonResult.failed(ResultCode.INTERNAL_SERVER_ERROR.getCode(), "服务器内部错误", ex.getMessage());
    }

}
