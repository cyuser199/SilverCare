package com.silvercare.appointment.dto;

/** 服务层统一返回：面向用户的中文提示 + 业务数据。 */
public record ServiceResult<T>(String message, T data) {
}
