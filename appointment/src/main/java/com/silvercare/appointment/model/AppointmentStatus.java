package com.silvercare.appointment.model;

/** 预约单状态。 */
public enum AppointmentStatus {

    /** 已预约（待就诊） */
    CONFIRMED("已预约"),
    /** 已取消 */
    CANCELLED("已取消"),
    /** 已完成就诊 */
    COMPLETED("已完成"),
    /** 爽约 */
    NO_SHOW("已爽约");

    private final String label;

    AppointmentStatus(String label) {
        this.label = label;
    }

    /** 面向用户的中文状态文案。 */
    public String label() {
        return label;
    }
}
