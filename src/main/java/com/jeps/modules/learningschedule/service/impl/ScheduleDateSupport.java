package com.jeps.modules.learningschedule.service.impl;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Tiện ích xử lý ngày học, thứ trong tuần, định dạng ngày và mốc kỳ thi JLPT cho lịch trình học.
 */
final class ScheduleDateSupport {

    static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ScheduleDateSupport() {
    }

    static Set<DayOfWeek> parseStudyDays(String studyDaysStr, List<String> requestedList) {
        if (requestedList != null && !requestedList.isEmpty()) {
            Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
            for (String day : requestedList) {
                DayOfWeek dow = parseSingleDayOfWeek(day);
                if (dow != null) {
                    result.add(dow);
                }
            }
            if (!result.isEmpty()) {
                return result;
            }
        }

        if (studyDaysStr != null && !studyDaysStr.isBlank()) {
            Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
            for (String token : studyDaysStr.split(",")) {
                DayOfWeek dow = parseSingleDayOfWeek(token.trim());
                if (dow != null) {
                    result.add(dow);
                }
            }
            if (!result.isEmpty()) {
                return result;
            }
        }

        return EnumSet.allOf(DayOfWeek.class);
    }

    static DayOfWeek parseSingleDayOfWeek(String str) {
        if (str == null || str.isBlank()) {
            return null;
        }
        String s = str.trim().toUpperCase(Locale.ROOT);
        try {
            return DayOfWeek.valueOf(s);
        } catch (IllegalArgumentException ignored) {
        }
        return switch (s) {
            case "2", "T2", "MON", "MONDAY" -> DayOfWeek.MONDAY;
            case "3", "T3", "TUE", "TUESDAY" -> DayOfWeek.TUESDAY;
            case "4", "T4", "WED", "WEDNESDAY" -> DayOfWeek.WEDNESDAY;
            case "5", "T5", "THU", "THURSDAY" -> DayOfWeek.THURSDAY;
            case "6", "T6", "FRI", "FRIDAY" -> DayOfWeek.FRIDAY;
            case "7", "T7", "SAT", "SATURDAY" -> DayOfWeek.SATURDAY;
            case "8", "CN", "SUN", "SUNDAY", "1" -> DayOfWeek.SUNDAY;
            default -> null;
        };
    }

    static String formatStudyDaysText(Set<DayOfWeek> studyDays) {
        if (studyDays == null || studyDays.size() == 7) {
            return "Tất cả các ngày (7 buổi/tuần)";
        }
        List<String> names = new ArrayList<>();
        for (DayOfWeek dow : DayOfWeek.values()) {
            if (studyDays.contains(dow)) {
                names.add(formatDayOfWeekShort(dow));
            }
        }
        return String.join(", ", names) + " (" + studyDays.size() + " buổi/tuần)";
    }

    static String formatDayOfWeekShort(DayOfWeek dow) {
        if (dow == null) {
            return "";
        }
        return switch (dow) {
            case MONDAY -> "Thứ 2";
            case TUESDAY -> "Thứ 3";
            case WEDNESDAY -> "Thứ 4";
            case THURSDAY -> "Thứ 5";
            case FRIDAY -> "Thứ 6";
            case SATURDAY -> "Thứ 7";
            case SUNDAY -> "Chủ nhật";
        };
    }

    static String formatDateWithDayOfWeek(LocalDate date) {
        if (date == null) {
            return "Chưa xác định";
        }
        return formatDayOfWeekShort(date.getDayOfWeek()) + ", " + date.format(DATE_FORMATTER);
    }

    static LocalDate findNextOrSameStudyDate(LocalDate date, Set<DayOfWeek> studyDays) {
        return findNextOrSameStudyDate(date, studyDays, Collections.emptySet());
    }

    static LocalDate findNextOrSameStudyDate(LocalDate date, Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates) {
        if (date == null) {
            return LocalDate.now();
        }
        if (studyDays == null || studyDays.isEmpty()) {
            studyDays = EnumSet.allOf(DayOfWeek.class);
        }
        LocalDate d = date;
        for (int i = 0; i < 365; i++) {
            if (studyDays.contains(d.getDayOfWeek()) && (leaveDates == null || !leaveDates.contains(d))) {
                return d;
            }
            d = d.plusDays(1);
        }
        return date;
    }

    static LocalDate findNextStudyDate(LocalDate date, Set<DayOfWeek> studyDays) {
        return findNextStudyDate(date, studyDays, Collections.emptySet());
    }

    static LocalDate findNextStudyDate(LocalDate date, Set<DayOfWeek> studyDays, Set<LocalDate> leaveDates) {
        return findNextOrSameStudyDate(date.plusDays(1), studyDays, leaveDates);
    }

    static LocalDate resolveTargetExamDate(String jlptPeriod, LocalDate customExamDate, LocalDate fallbackDate) {
        if ("DEC_2026".equalsIgnoreCase(jlptPeriod)) {
            return LocalDate.of(2026, 12, 6);
        } else if ("JUL_2027".equalsIgnoreCase(jlptPeriod)) {
            return LocalDate.of(2027, 7, 4);
        } else if ("DEC_2027".equalsIgnoreCase(jlptPeriod)) {
            return LocalDate.of(2027, 12, 5);
        }
        if (customExamDate != null) {
            return customExamDate;
        }
        return fallbackDate;
    }
}
