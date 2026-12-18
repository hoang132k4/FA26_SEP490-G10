package com.jeps.modules.course.entity;

import com.jeps.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "lessons")
@org.hibernate.annotations.SQLRestriction("exam_id is null or exam_id in (select ex.exam_id from exams ex where upper(ex.exam_type) in ('MIDTERM', 'FINAL'))")
@AttributeOverride(name = "id", column = @Column(name = "lesson_id"))
public class Lesson extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "order_index", nullable = false)
    @Builder.Default
    private Integer orderIndex = 1;

    @Column(name = "section_name", length = 150)
    @Builder.Default
    private String sectionName = "Chương 1: Kiến thức nền tảng";

    @Column(name = "duration_minutes")
    @Builder.Default
    private Integer durationMinutes = 20;

    @Column(name = "lesson_type", length = 30)
    @Builder.Default
    private String lessonType = "VIDEO"; // VIDEO, READING, PRACTICE, QUIZ

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "skill_type", length = 50)
    private String skillType;

    @Column(name = "status", length = 30)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "is_free_preview")
    @Builder.Default
    private Boolean isFreePreview = false;

    @Column(name = "exam_id")
    private Long examId;

    public Boolean getIsFreePreview() {
        return Boolean.TRUE.equals(this.isFreePreview);
    }

    public boolean isFreePreview() {
        return Boolean.TRUE.equals(this.isFreePreview);
    }

    public boolean isExam() {
        return examId != null || "EXAM".equalsIgnoreCase(lessonType) || "EXAM".equalsIgnoreCase(skillType);
    }

    public String getTypeBadgeClass() {
        if (isExam()) return "bg-warning text-dark";
        if (lessonType == null) return "bg-secondary";
        return switch (lessonType.toUpperCase()) {
            case "VIDEO", "THEORY" -> "bg-primary text-white";
            case "READING" -> "bg-info text-white";
            case "PRACTICE" -> "bg-warning text-dark";
            case "QUIZ" -> "bg-success text-white";
            case "EXAM" -> "bg-warning text-dark";
            default -> "bg-secondary text-white";
        };
    }

    public String getTypeIcon() {
        if (isExam()) return "bi-award-fill";
        if (lessonType == null) return "bi-journal-text";
        return switch (lessonType.toUpperCase()) {
            case "VIDEO", "THEORY" -> "bi-journal-bookmark-fill";
            case "READING" -> "bi-book-half";
            case "PRACTICE" -> "bi-pencil-square";
            case "QUIZ" -> "bi-question-circle-fill";
            case "EXAM" -> "bi-award-fill";
            default -> "bi-journal-text";
        };
    }

    public String getTypeDisplayName() {
        if (isExam()) return "Bài thi khóa học";
        if (lessonType == null) return "Bài học";
        return switch (lessonType.toUpperCase()) {
            case "VIDEO", "THEORY" -> "Bài học lý thuyết";
            case "READING" -> "Bài đọc & Ngữ liệu";
            case "PRACTICE" -> "Thực hành ứng dụng";
            case "QUIZ" -> "Trắc nghiệm kiến thức";
            case "EXAM" -> "Bài thi khóa học";
            default -> lessonType;
        };
    }

    public String getTypeLabel() {
        return getTypeDisplayName();
    }
}
