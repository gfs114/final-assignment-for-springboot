package com.example.backend.exception;

import lombok.Data;

@Data
public class BusinessException extends RuntimeException {

    private int errorCode;

    public BusinessException(String message, int errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

}
