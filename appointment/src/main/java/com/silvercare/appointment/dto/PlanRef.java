package com.silvercare.appointment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 智能体计划中与预约相关的信息（对齐项目规范的 Plan 字段）。
 *
 * <p>{@code hospital}、{@code department} 既可以是中文名称 / 口语别名（如“市一医院”“眼科”），
 * 也可以是编号（如 H001、D004）；{@code date} 统一为 {@code YYYY-MM-DD}。
 * {@code flexible}、{@code accompany}、{@code remind}、{@code recipient} 由智能体与日程通知模块使用，
 * 预约模块原样接收、不做修改。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PlanRef(
        String hospital,
        String department,
        String date,
        String period,
        Boolean flexible,
        Boolean accompany,
        Boolean remind,
        String recipient) {
}
