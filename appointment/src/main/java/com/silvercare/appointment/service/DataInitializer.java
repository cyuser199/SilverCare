package com.silvercare.appointment.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时若号源表为空则自动写入模拟数据（H2 内存库每次启动都会执行）。 */
@Component
public class DataInitializer implements ApplicationRunner {

    private final MockDataService mockDataService;

    public DataInitializer(MockDataService mockDataService) {
        this.mockDataService = mockDataService;
    }

    @Override
    public void run(ApplicationArguments args) {
        mockDataService.resetIfEmpty();
    }
}
