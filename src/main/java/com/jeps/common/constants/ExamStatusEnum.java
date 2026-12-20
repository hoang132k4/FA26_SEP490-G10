package com.jeps.common.constants;

public enum ExamStatusEnum {
    DRAFT,
    SCHEDULED,
    PUBLISHED,
    ACTIVE,
    ARCHIVED;

    public static boolean isPublished(String status) {
        return "PUBLISHED".equals(status) || "ACTIVE".equals(status);
    }

    public static String label(String status) {
        if (status == null) return "";
        return "ACTIVE".equals(status) ? "PUBLISHED" : status;
    }
}
