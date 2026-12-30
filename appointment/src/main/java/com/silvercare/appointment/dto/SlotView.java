package com.silvercare.appointment.dto;

import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonFormat;

/** 号源时段视图。 */
public record SlotView(
        String slotId,
        String hospitalId,
        String hospitalName,
        String departmentId,
        String departmentName,
        String location,
        String date,
        String weekday,
        String period,
        @JsonFormat(pattern = "HH:mm") LocalTime startTime,
        @JsonFormat(pattern = "HH:mm") LocalTime endTime,
        String doctor,
        int capacity,
        int booked,
        int remaining,
        String status) {
}
