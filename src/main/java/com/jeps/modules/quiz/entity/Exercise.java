package com.jeps.modules.quiz.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
// Keep the Java type used by existing controllers; persistence uses the canonical quiz table.
@Table(name = "quizzes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Exercise {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "quiz_id")
    private Long exerciseId;

    @Column(name = "lesson_id")
    private Long lessonId;

    @Column(name = "quiz_title")
    private String exerciseTitle;

    @Column(name = "total_questions")
    private Integer totalQuestions;

    @Column(name = "passing_score")
    private Integer passingScore;

    @Column(name = "status")
    private String status;

    @Column(name = "owner_user_id")
    private Long ownerUserId;

    public Long getId() {
        return exerciseId;
    }

    public void setId(Long id) {
        this.exerciseId = id;
    }
}
