package com.jeps.modules.learningschedule.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LeaveDayOptionDto;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LeaveRecordDto;
import com.jeps.modules.learningschedule.dto.LearningScheduleDtos.LearningScheduleTimelineItemDto;
import lombok.extern.slf4j.Slf4j;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Tiện ích đọc/ghi và xử lý danh sách báo nghỉ (leave_records JSONB) cho lịch trình học.
 */
@Slf4j
final class LeaveRecordSupport {

    private LeaveRecordSupport() {
    }

    static List<LeaveRecordDto> parseLeaveRecords(ObjectMapper objectMapper, String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            LocalDate today = LocalDate.now();
            List<LeaveRecordDto> list = objectMapper.readValue(json, new TypeReference<List<LeaveRecordDto>>() {
            });
            for (LeaveRecordDto r : list) {
                if (r.getStartDate() != null) {
                    r.setStartDateFormatted(r.getStartDate().format(ScheduleDateSupport.DATE_FORMATTER));
                }
                if (r.getEndDate() != null) {
                    r.setEndDateFormatted(r.getEndDate().format(ScheduleDateSupport.DATE_FORMATTER));
                }
                if (r.getStartDate() != null && r.getEndDate() != null) {
                    r.setTotalDays((int) ChronoUnit.DAYS.between(r.getStartDate(), r.getEndDate()) + 1);
                    r.setActiveNow(!today.isBefore(r.getStartDate()) && !today.isAfter(r.getEndDate()));
                    r.setUpcoming(r.getStartDate().isAfter(today));
                }
            }
            return list;
        } catch (Exception ex) {
            log.warn("Failed to parse leave_records JSON: {}", json, ex);
            return new ArrayList<>();
        }
    }

    static String serializeLeaveRecords(ObjectMapper objectMapper, List<LeaveRecordDto> records) {
        if (records == null || records.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(records);
        } catch (Exception ex) {
            log.error("Failed to serialize leave_records: {}", records, ex);
            throw new IllegalStateException("Không thể lưu danh sách báo nghỉ. Vui lòng thử lại.", ex);
        }
    }

    static Set<LocalDate> extractLeaveDates(List<LeaveRecordDto> records) {
        Set<LocalDate> dates = new HashSet<>();
        if (records == null) {
            return dates;
        }
        for (LeaveRecordDto r : records) {
            if (r.getStartDate() != null && r.getEndDate() != null && !r.getStartDate().isAfter(r.getEndDate())) {
                LocalDate cur = r.getStartDate();
                while (!cur.isAfter(r.getEndDate())) {
                    dates.add(cur);
                    cur = cur.plusDays(1);
                }
            }
        }
        return dates;
    }

    static void sortLeaveRecordsNearestFirst(List<LeaveRecordDto> records, LocalDate today) {
        records.removeIf(r -> r == null || r.getStartDate() == null);
        records.sort((a, b) -> {
            LocalDate aEnd = a.getEndDate() != null ? a.getEndDate() : a.getStartDate();
            LocalDate bEnd = b.getEndDate() != null ? b.getEndDate() : b.getStartDate();
            boolean aPast = aEnd.isBefore(today);
            boolean bPast = bEnd.isBefore(today);
            if (aPast != bPast) {
                return aPast ? 1 : -1;
            }
            return aPast ? bEnd.compareTo(aEnd) : a.getStartDate().compareTo(b.getStartDate());
        });
    }

    static List<LeaveDayOptionDto> buildUpcomingStudyDays(LocalDate fromDate, LocalDate today, LocalDate lastPlannedDate,
            Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates, List<LearningScheduleTimelineItemDto> timelineItems) {
        List<LeaveDayOptionDto> options = new ArrayList<>();
        if (lastPlannedDate == null || lastPlannedDate.isBefore(fromDate) || studyDays == null || studyDays.isEmpty()) {
            return options;
        }

        Map<LocalDate, int[]> plannedLoad = new HashMap<>();
        for (LearningScheduleTimelineItemDto item : timelineItems) {
            if (item.getPlannedDate() == null || item.getPlannedDate().isBefore(fromDate)
                    || "COMPLETED".equalsIgnoreCase(item.getStatus())) {
                continue;
            }
            int[] load = plannedLoad.computeIfAbsent(item.getPlannedDate(), d -> new int[2]);
            load[0]++;
            load[1] += item.getDurationMinutes() != null ? item.getDurationMinutes() : 0;
        }

        for (LocalDate date = fromDate; !date.isAfter(lastPlannedDate); date = date.plusDays(1)) {
            if (!studyDays.contains(date.getDayOfWeek())) {
                continue;
            }
            int[] load = plannedLoad.getOrDefault(date, new int[2]);
            options.add(LeaveDayOptionDto.builder()
                    .date(date)
                    .isoDate(date.toString())
                    .dateFormatted(date.format(ScheduleDateSupport.DATE_FORMATTER))
                    .dayOfWeekLabel(ScheduleDateSupport.formatDayOfWeekShort(date.getDayOfWeek()))
                    .lessonCount(load[0])
                    .totalMinutes(load[1])
                    .today(date.equals(today))
                    .onLeave(leaveDates != null && leaveDates.contains(date))
                    .build());
        }
        return options;
    }
}
