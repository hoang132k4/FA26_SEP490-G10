package com.jeps.modules.aisupplementary.service;

import com.jeps.modules.course.entity.Lesson;

import java.util.List;
import java.util.Locale;

/**
 * Bài học mà học viên được phép thấy: bỏ các bài quản lý đang ẩn (status = INACTIVE).
 */
public final class LearnerVisibleLessons {

    private LearnerVisibleLessons() {
    }

    public static boolean isVisible(Lesson lesson) {
        if (lesson == null) return false;
        String status = lesson.getStatus();
        return status == null || status.isBlank() || "ACTIVE".equals(status.trim().toUpperCase(Locale.ROOT));
    }

    public static List<Lesson> filter(List<Lesson> lessons) {
        if (lessons == null || lessons.isEmpty()) return lessons == null ? List.of() : lessons;
        return lessons.stream().filter(LearnerVisibleLessons::isVisible).toList();
    }
}
