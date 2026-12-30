package com.silvercare.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 预约请求（REST 与智能体 book 工具共用）。
 *
 * @param userId     就诊人编号（对应成员五用户模块的 user_id）
 * @param patientName 就诊人姓名
 * @param phone      11 位手机号
 * @param hospitalId 医院编号
 * @param departmentId 科室编号
 * @param slotId     号源时段编号
 * @param confirmId  确认编号（智能体核对计划后下发的 UUID），重复提交时用于去重；普通 REST 调用可不传
 * @param remark     备注（如行动不便需轮椅）
 */
public record BookAppointmentRequest(
        @NotBlank(message = "就诊人编号 userId 不能为空")
        @Pattern(regexp = "^$|^[A-Za-z0-9_\\-]{4,20}$", message = "就诊人编号 userId 仅支持 4-20 位字母、数字、下划线或连字符")
        String userId,

        @NotBlank(message = "就诊人姓名不能为空")
        @Size(min = 2, max = 20, message = "就诊人姓名长度需为 2-20 个字符")
        String patientName,

        @NotBlank(message = "手机号不能为空")
        @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号需为 11 位中国大陆手机号")
        String phone,

        @NotBlank(message = "医院编号 hospitalId 不能为空")
        String hospitalId,

        @NotBlank(message = "科室编号 departmentId 不能为空")
        String departmentId,

        @NotBlank(message = "号源编号 slotId 不能为空")
        String slotId,

        @Size(max = 64, message = "确认编号 confirmId 长度不能超过 64 个字符")
        String confirmId,

        @Size(max = 200, message = "备注 remark 长度不能超过 200 个字符")
        String remark) {
}
