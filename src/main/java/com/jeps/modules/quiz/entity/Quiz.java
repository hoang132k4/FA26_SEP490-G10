package com.jeps.modules.quiz.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "quizzes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Quiz {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "quiz_id")
    private Long quizId;

    @Column(name = "lesson_id")
    private Long lessonId;

    @Column(name = "quiz_title")
    private String quizTitle;

    @Column(name = "total_questions")
    private Integer totalQuestions;

    @Column(name = "passing_score")
    private Integer passingScore;

    @Column(name = "status")
    private String status;

    @Column(name = "owner_user_id")
    private Long ownerUserId;

    public Long getId() {
        return quizId;
    }

    public void setId(Long id) {
        this.quizId = id;
    }

    public boolean isPublicPractice() {
        return ownerUserId == null && (status == null || status.isBlank()
                || "PUBLISHED".equalsIgnoreCase(status) || "ACTIVE".equalsIgnoreCase(status));
    }

    public boolean isAccessibleTo(Long userId) {
        return ownerUserId == null ? isPublicPractice() : ownerUserId.equals(userId);
    }
}
