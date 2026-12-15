package com.jeps.modules.quiz.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class QuizQuestionForm {
    private List<Long> questionIds;
}
