package com.jeps.modules.quiz.service;

import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Quiz;

import java.util.List;
import java.util.Map;

public interface QuizService {

    Quiz getOrCreateQuizForLesson(Long lessonId);

    Quiz getQuiz(Long quizId);

    List<QuizQuestionDto> getQuestionsForQuiz(Long quizId);

    QuizResultDto submitQuiz(Long quizId, Long userId, Map<Long, String> answers);

    QuizResultDto getResult(Long resultId);

    QuizResultDto getLatestResult(Long quizId, Long userId);

    QuizResultDto getLatestResultSummary(Long quizId, Long userId);

    List<Long> getRequiredPracticeQuizIds(Long lessonId);

    boolean hasPassedRequiredPractice(Long lessonId, Long userId);

    void seedQuizQuestionsForLesson(Long lessonId);
}
