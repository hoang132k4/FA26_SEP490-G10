package com.jeps.modules.quiz.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "quiz_result_details")
@IdClass(QuizResultDetailId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuizResultDetail {

    @Id
    @Column(name = "quiz_result_id")
    private Long quizResultId;

    @Id
    @Column(name = "question_id")
    private Long questionId;

    @Column(name = "selected_option")
    private String selectedOption;

    @Column(name = "is_correct")
    private Boolean isCorrect;
}
