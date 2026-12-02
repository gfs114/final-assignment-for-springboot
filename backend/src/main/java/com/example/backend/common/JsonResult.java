package com.example.backend.common;

import lombok.Data;

@Data
public class JsonResult<T> {

    private Integer code;
    private String message;
    private T data;

    private JsonResult(Integer code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    public static <T> JsonResult<T> success(String message) {
        return new JsonResult<>(ResultCode.SUCCESS.getCode(), message, null);
    }

    public static <T> JsonResult<T> success(String message, T data) {
        return new JsonResult<>(ResultCode.SUCCESS.getCode(), message, data);
    }

    public static <T> JsonResult<T> success(int code, String message, T data) {
        return new JsonResult<>(code, message, data);
    }

    public static <T> JsonResult<T> failed(String message) {
        return new JsonResult<>(ResultCode.FAILED.getCode(), message, null);
    }

    public static <T> JsonResult<T> failed(ResultCode resultCode) {
        return new JsonResult<>(resultCode.getCode(), resultCode.getMessage(), null);
    }

    public static <T> JsonResult<T> failed(int code, String message) {
        return new JsonResult<>(code, message, null);
    }

    public static <T> JsonResult<T> failed(int code, String message, T data) {
        return new JsonResult<>(code, message, data);
    }

}
