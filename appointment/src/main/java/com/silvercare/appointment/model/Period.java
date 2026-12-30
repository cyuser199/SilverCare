package com.silvercare.appointment.model;

import java.util.Map;

import com.silvercare.appointment.common.BusinessException;
import com.silvercare.appointment.common.ErrorCode;

/**
 * 就诊时段枚举。对外 JSON 使用中文标签（上午 / 下午），数据库存储枚举名（MORNING / AFTERNOON）。
 */
public enum Period {

    MORNING("上午"),
    AFTERNOON("下午");

    private final String label;

    Period(String label) {
        this.label = label;
    }

    /** 页面与接口展示用的中文标签。 */
    public String label() {
        return label;
    }

    /**
     * 把“上午 / 下午”或枚举名（MORNING / AFTERNOON）转换为枚举，空值返回 {@code null}。
     */
    public static Period fromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.trim();
        for (Period p : values()) {
            if (p.label.equals(t) || p.name().equalsIgnoreCase(t)) {
                return p;
            }
        }
        throw new BusinessException(
                ErrorCode.VALIDATION_ERROR,
                "时段参数只能为「上午」或「下午」",
                Map.of("field", "period", "value", t));
    }
}
