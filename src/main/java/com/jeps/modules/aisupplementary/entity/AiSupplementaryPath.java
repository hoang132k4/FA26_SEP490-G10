package com.jeps.modules.aisupplementary.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lưu tiến độ hoàn thành từng bài học và gói ôn tập bổ trợ AI theo từng cặp học viên - khóa học.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "learning_paths")
public class AiSupplementaryPath {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "learning_path_id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "result_id")
    private Long resultId;

    @Column(name = "daily_hours_setup", nullable = false)
    @Builder.Default
    private BigDecimal dailyHoursSetup = BigDecimal.ZERO;

    @Column(name = "target_level", nullable = false, length = 10)
    private String targetLevel;

    @Column(name = "current_level", length = 10)
    private String currentLevel;

    @Column(name = "path_status", nullable = false, length = 30)
    @Builder.Default
    private String pathStatus = "ACTIVE";

    @Column(name = "scheduled_date", nullable = false)
    @Builder.Default
    private LocalDate scheduledDate = LocalDate.now();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "lesson_progress", columnDefinition = "jsonb")
    private String lessonProgress;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ai_supplementary_plan", columnDefinition = "jsonb")
    private String aiSupplementaryPlan;

    @Column(name = "ai_plan_week_end")
    private LocalDate aiPlanWeekEnd;
}
