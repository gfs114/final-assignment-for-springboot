package com.example.backend.exception;

import lombok.Getter;

/** 自定义业务异常，携带对应 HTTP/业务错误码，由 GlobalExceptionHandler 统一转为 JsonResult。 */
@Getter
public class BusinessException extends RuntimeException {

    private final int errorCode;

    public BusinessException(String message) {
        super(message);
        this.errorCode = 400;
    }

    public BusinessException(String message, int errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

}
