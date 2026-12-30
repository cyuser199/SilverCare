package com.silvercare.appointment.model;

import java.time.LocalDateTime;

/**
 * 医院。
 *
 * @param alias 医院别名（逗号分隔），供智能体把“市一医院”等口语名称解析为医院编号
 */
public record Hospital(
        String id,
        String name,
        String alias,
        String level,
        String address,
        String phone,
        String intro,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
