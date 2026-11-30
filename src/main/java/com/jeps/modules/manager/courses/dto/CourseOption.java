package com.jeps.modules.manager.courses.dto;

/**
 * Dữ liệu khóa học dùng cho các trang quản lý và trang quản lý bài học.
 */
public record CourseOption(long id, String title, String code, String level, String status, int lessonCount,
                           String shortDescription, String description, String thumbnailUrl, Double price,
                           Double discountPrice, Integer durationMinutes, String coveredSkills, Boolean featured) {
}
