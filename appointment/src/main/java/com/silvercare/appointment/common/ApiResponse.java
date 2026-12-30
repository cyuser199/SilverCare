package com.silvercare.appointment.common;

/**
 * 统一响应信封：成功与失败使用同一结构，便于前端与智能体统一处理。
 *
 * @param success 是否成功
 * @param code    业务码，成功固定为 {@code OK}
 * @param message 面向用户的中文提示（可直接播报）
 * @param data    业务数据；失败时为附加信息（字段错误列表、备选日期时段等）
 */
public record ApiResponse<T>(boolean success, String code, String message, T data) {

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, ErrorCode.OK.name(), message, data);
    }

    public static <T> ApiResponse<T> fail(ErrorCode code, String message, T data) {
        return new ApiResponse<>(false, code.name(), message, data);
    }
}
