package com.jeps.modules.quiz.entity;

import lombok.*;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuizQuestionId implements Serializable {
    private Long quizId;
    private Long questionId;
}
