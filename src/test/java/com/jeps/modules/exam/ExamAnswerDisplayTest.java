package com.jeps.modules.exam;

import com.jeps.modules.exam.dto.OptionDto;
import com.jeps.modules.exam.dto.QuestionDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExamAnswerDisplayTest {

    @Test
    void unansweredQuestion_displaysNoSelection() {
        QuestionDto question = QuestionDto.builder().options(null).build();

        assertEquals("(Chưa chọn)", question.getUserAnswerDisplay());
        assertEquals("", question.getCorrectAnswerDisplay());
    }

    @Test
    void selectedAndCorrectAnswer_displayLabelAndTrimmedText() {
        OptionDto answer = OptionDto.builder().id(2L).label(" B ").text("  Đáp án đúng  ").correct(true).build();
        QuestionDto question = QuestionDto.builder().userAnswerId(2L).options(List.of(
                OptionDto.builder().id(1L).label("A.").text("Sai").correct(false).build(), answer)).build();

        assertEquals("B. Đáp án đúng", question.getUserAnswerDisplay());
        assertEquals("B. Đáp án đúng", question.getCorrectAnswerDisplay());
    }

    @Test
    void blankLabelAndNullText_doNotAddPrefix() {
        OptionDto answer = OptionDto.builder().id(2L).label(" ").text(null).correct(true).build();
        QuestionDto question = QuestionDto.builder().userAnswerId(2L).options(List.of(answer)).build();

        assertEquals("", question.getUserAnswerDisplay());
        assertEquals("", question.getCorrectAnswerDisplay());
    }

    @Test
    void missingSelectedOption_displaysNoSelectionButKeepsCorrectAnswer() {
        QuestionDto question = QuestionDto.builder().userAnswerId(99L).options(List.of(
                OptionDto.builder().id(null).label("A").text("Sai").correct(false).build(),
                OptionDto.builder().id(2L).label("B.").text("Đúng").correct(true).build())).build();

        assertEquals("(Chưa chọn)", question.getUserAnswerDisplay());
        assertEquals("B. Đúng", question.getCorrectAnswerDisplay());
    }

    @Test
    void missingOptionsAndNullLabel_displaySafely() {
        QuestionDto question = QuestionDto.builder().userAnswerId(2L).options(null).build();
        OptionDto option = OptionDto.builder().id(2L).label(null).text("  Đúng  ").correct(true).build();

        assertEquals("(Chưa chọn)", question.getUserAnswerDisplay());
        assertEquals("", question.getCorrectAnswerDisplay());
        assertEquals("", option.getDisplayLabel());
        question.setOptions(List.of(option));
        assertEquals("Đúng", question.getUserAnswerDisplay());
        assertEquals("Đúng", question.getCorrectAnswerDisplay());
    }
}
