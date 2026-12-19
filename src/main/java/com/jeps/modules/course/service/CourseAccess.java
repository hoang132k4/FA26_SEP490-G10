package com.jeps.modules.course.service;

import com.jeps.modules.course.entity.Course;

public final class CourseAccess {
    private CourseAccess() {}

    public static boolean isDraft(Course course) {
        return course != null && "DRAFT".equalsIgnoreCase(status(course));
    }

    public static boolean isPublic(Course course) {
        String status = status(course);
        return "PUBLISHED".equalsIgnoreCase(status) || "ACTIVE".equalsIgnoreCase(status)
                || "PUBLIC".equalsIgnoreCase(status);
    }

    private static String status(Course course) {
        return course == null || course.getStatus() == null ? "" : course.getStatus().trim();
    }
}
