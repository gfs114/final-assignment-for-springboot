package com.example.backend.common;

/** 统一业务响应状态码枚举，集中管理常用 HTTP 与业务错误码及默认提示文案。 */
public enum ResultCode {

    SUCCESS(200, "操作成功"),
    FAILED(5001, "操作失败"),
    BAD_REQUEST(400, "请求错误"),
    UNAUTHORIZED(401, "未登录或 Token 已过期"),
    FORBIDDEN(403, "权限不足"),
    NOT_FOUND(404, "找不到资源"),
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),
    UNSUPPORTED_MEDIA_TYPE(415, "请求内容类型不支持"),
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
