package com.jeps.modules.quiz.dto;

public record ExerciseQuestionRow(long questionId, String content, String questionType,
                                  String jlptLevel, String skillType,
                                  String options, String answerKey) {}
