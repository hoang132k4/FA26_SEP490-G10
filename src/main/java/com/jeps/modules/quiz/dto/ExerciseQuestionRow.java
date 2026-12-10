package com.jeps.modules.quiz.dto;

public record ExerciseQuestionRow(long questionId, String content, String questionType,
                                  String jlptLevel, String skillType,
                                  String options, String answerKey,
                                  Long parentId, String audioUrl) {

    public ExerciseQuestionRow(long questionId, String content, String questionType,
                               String jlptLevel, String skillType) {
        this(questionId, content, questionType, jlptLevel, skillType, null, null, null, null);
    }

    public ExerciseQuestionRow(long questionId, String content, String questionType,
                               String jlptLevel, String skillType,
                               String options, String answerKey) {
        this(questionId, content, questionType, jlptLevel, skillType, options, answerKey, null, null);
    }
}
