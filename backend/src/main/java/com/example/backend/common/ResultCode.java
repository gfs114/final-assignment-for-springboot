package com.example.backend.common;

public enum ResultCode {

    SUCCESS(200, "操作成功"),
    FAILED(5001, "操作失败"),
    NOT_FOUND(404, "找不到资源"),
    BAD_REQUEST(400, "请求错误"),
    INTERNAL_SERVER_ERROR(500, "服务器内部错误");

    private final Integer code;
    private final String message;

    ResultCode(Integer code, String message) {
        this.code = code;
        this.message = message;
    }

    public Integer getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

}
