package com.silvercare.appointment.service;

import java.io.InputStream;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 模拟数据模板加载器：读取 {@code classpath:seed/mock-data.json}。
 */
@Component
public class SeedDataLoader {

    private final SeedFile seed;

    public SeedDataLoader(ObjectMapper objectMapper) {
        try (InputStream in = new ClassPathResource("seed/mock-data.json").getInputStream()) {
            this.seed = objectMapper.readValue(in, SeedFile.class);
        } catch (Exception e) {
            throw new IllegalStateException("加载模拟数据 seed/mock-data.json 失败", e);
        }
    }

    public SeedFile seed() {
        return seed;
    }

    /** 种子文件结构。号源模板的 dayOffset 为相对基准日的天数。 */
    public record SeedFile(
            String version,
            List<SeedHospital> hospitals,
            List<SeedDepartment> departments,
            List<SeedSlotTemplate> slotTemplates) {
    }

    public record SeedHospital(String id, String name, String alias, String level, String address, String phone,
                               String intro) {
    }

    public record SeedDepartment(String id, String hospitalId, String name, String alias, String location,
                                 String description) {
    }

    public record SeedSlotTemplate(String hospitalId, String departmentId, int dayOffset, String period,
                                   String startTime, String endTime, String doctor, int capacity, int booked,
                                   String status) {
    }
}
