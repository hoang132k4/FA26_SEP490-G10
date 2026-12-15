package com.jeps.modules.quiz.dto;

public record QuizQuestionRow(long questionId, String content, String questionType,
                              String jlptLevel, String skillType,
                              String options, String answerKey,
                              Long parentId, String audioUrl) {}
