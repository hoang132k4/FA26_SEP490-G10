package com.jeps.modules.quiz.entity;

import lombok.*;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuizResultDetailId implements Serializable {
    private Long quizResultId;
    private Long questionId;
}
