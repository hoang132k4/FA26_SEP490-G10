package com.jeps.modules.learningschedule.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Lưu lịch sử các lần AI đề xuất & điều chỉnh lộ trình ôn bổ trợ theo tuần.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "learning_recommendations")
public class LearningRecommendation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "recommendation_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "week_end_date")
    private LocalDate weekEndDate;

    @Column(name = "weak_skills", length = 255)
    private String weakSkills;

    @Column(name = "summary", columnDefinition = "TEXT")
    private String summary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "recommended_lessons", columnDefinition = "jsonb")
    private String recommendedLessons;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "plan_payload", columnDefinition = "jsonb")
    private String planPayload;

    @Column(name = "status", length = 30)
    @Builder.Default
    private String status = "ACCEPTED";

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
