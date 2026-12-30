package com.silvercare.appointment.common;

/**
 * 业务异常：携带错误码、面向用户的提示语以及结构化附加数据（如无号时的备选日期与时段）。
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode code;
    private final transient Object data;

    public BusinessException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public BusinessException(ErrorCode code, String message, Object data) {
        super(message);
        this.code = code;
        this.data = data;
    }

    public ErrorCode code() {
        return code;
    }

    public Object data() {
        return data;
    }

    public int httpStatus() {
        return code.httpStatus();
    }

    public ApiResponse<Object> toResponse() {
        return ApiResponse.fail(code, getMessage(), data);
    }
}
