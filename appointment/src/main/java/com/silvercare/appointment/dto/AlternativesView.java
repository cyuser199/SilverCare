package com.silvercare.appointment.dto;

import java.time.LocalTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

/** 无号推荐：目标日期当天的其他可选时段 + 其他可选日期及具体时段。 */
public record AlternativesView(
        List<AltSlotView> sameDateSlots,
        List<AltDateView> otherDates,
        String summary,
        String searchMode) {

    /** 备选时段（精简视图）。 */
    public record AltSlotView(
            String slotId,
            String date,
            String weekday,
            String period,
            @JsonFormat(pattern = "HH:mm") LocalTime startTime,
            @JsonFormat(pattern = "HH:mm") LocalTime endTime,
            String doctor,
            int remaining) {
    }

    /** 某个备选日期下所有有余量的时段。 */
    public record AltDateView(
            String date,
            String weekday,
            int slotCount,
            int totalRemaining,
            List<AltSlotView> slots) {
    }
}
