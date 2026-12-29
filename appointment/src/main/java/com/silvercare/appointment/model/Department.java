package com.silvercare.appointment.model;

import java.time.LocalDateTime;

/**
 * 科室。
 *
 * @param alias 科室别名（逗号分隔），如“心内科”“眼科门诊”
 */
public record Department(
        String id,
        String hospitalId,
        String name,
        String alias,
        String location,
        String description,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
