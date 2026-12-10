package com.jeps.modules.quiz.service;

import com.jeps.modules.quiz.dto.QuizQuestionDto;
import com.jeps.modules.quiz.dto.QuizResultDto;
import com.jeps.modules.quiz.entity.Exercise;

import java.util.List;
import java.util.Map;

public interface QuizService {

    Exercise getOrCreateExerciseForLesson(Long lessonId);

    Exercise getExercise(Long exerciseId);

    List<QuizQuestionDto> getQuestionsForExercise(Long exerciseId);

    QuizResultDto submitQuiz(Long exerciseId, Long userId, Map<Long, String> answers);

    QuizResultDto getResult(Long resultId);

    /** Kết quả nộp gần nhất của learner cho bài tập; null nếu chưa nộp lần nào. */
    QuizResultDto getLatestResult(Long exerciseId, Long userId);

    /**
     * Bản nhẹ của {@link #getLatestResult}: chỉ số câu đúng / tổng / % / đạt và đáp án đã chọn của từng câu
     * (questions chỉ có questionId + userSelectedLabel), không nạp nội dung câu hỏi. Chưa nộp lần nào thì trả về null.
     */
    QuizResultDto getLatestResultSummary(Long exerciseId, Long userId);

    /**
     * Bài luyện tập của bài học mà learner phải nộp đạt mới được tính là đã học
     * (bài tập có câu hỏi; không tính bài tập do nút "Làm bài trắc nghiệm" tự sinh).
     */
    List<Long> getRequiredPracticeExerciseIds(Long lessonId);

    /** true nếu bài học không có bài luyện tập bắt buộc, hoặc learner đã nộp đạt tất cả. */
    boolean hasPassedRequiredPractice(Long lessonId, Long userId);

    void seedQuizQuestionsForLesson(Long lessonId);
}
