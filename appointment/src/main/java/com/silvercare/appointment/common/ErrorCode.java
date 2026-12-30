package com.silvercare.appointment.common;

/**
 * 预约模块统一错误码。
 *
 * <p>所有对外错误响应体均为 {@code {"success": false, "code": "...", "message": "...", "data": ...}}，
 * 智能体按 {@code code} 做分支处理，{@code message} 可直接向老年用户播报，页面不直接展示英文状态码。
 */
public enum ErrorCode {

    /** 成功 */
    OK(200),

    // ---- 400 参数 / 业务规则 ----
    /** 参数校验未通过（必填缺失、格式错误等） */
    VALIDATION_ERROR(400),
    /** 科室不属于所选医院 */
    DEPARTMENT_HOSPITAL_MISMATCH(400),
    /** 号源不属于所选医院 / 科室 */
    SLOT_DEPARTMENT_MISMATCH(400),
    /** 日期早于今天或超出可预约窗口（今天起 14 天） */
    DATE_OUT_OF_RANGE(400),
    /** 改期目标与原号源相同 */
    SAME_SLOT_RESCHEDULE(400),
    /** 跨医院 / 跨科室改期 */
    RESCHEDULE_DEPT_MISMATCH(400),
    /** 智能体调用了不存在的工具 */
    TOOL_NOT_FOUND(400),

    // ---- 404 资源不存在 ----
    HOSPITAL_NOT_FOUND(404),
    DEPARTMENT_NOT_FOUND(404),
    SLOT_NOT_FOUND(404),
    APPOINTMENT_NOT_FOUND(404),
    /** 接口路径不存在 */
    NOT_FOUND(404),

    // ---- 405 ----
    METHOD_NOT_ALLOWED(405),

    // ---- 409 状态冲突 ----
    /** 号源停诊 */
    SLOT_CLOSED(409),
    /** 号源已约满 */
    SLOT_FULL(409),
    /** 指定日期该科室没有排班 */
    NO_SLOT_FOR_DATE(409),
    /** 重复预约：同一就诊人、同一医院、同一科室、同一日期已有有效预约 */
    DUPLICATE_APPOINTMENT(409),
    /** 同一就诊人有效预约数达到上限 */
    ACTIVE_LIMIT_EXCEEDED(409),
    /** 预约单不是“已预约”状态（已取消 / 已完成 / 爽约），不能改期或取消 */
    APPOINTMENT_NOT_ACTIVE(409),
    /** 预约单被并发的改期/取消操作先行修改（号源已变更），本次操作未生效，请刷新后重试 */
    CONCURRENT_MODIFICATION(409),

    // ---- 500 ----
    INTERNAL_ERROR(500);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
