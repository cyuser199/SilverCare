package com.silvercare.appointment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 银发暖诊 · 医院与预约管理模块启动类。
 *
 * <p>独立运行时默认监听 {@code 127.0.0.1:18088}，提供 医院/科室/号源查询、预约、改期、取消
 * 以及供智能体调用的工具接口（{@code /api/v1/agent/tools}、{@code /api/v1/agent/invoke}）。
 */
@SpringBootApplication
public class AppointmentApplication {

    public static void main(String[] args) {
        SpringApplication.run(AppointmentApplication.class, args);
    }
}
