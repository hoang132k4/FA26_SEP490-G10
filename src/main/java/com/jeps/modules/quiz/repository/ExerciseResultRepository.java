package com.jeps.modules.quiz.repository;

import com.jeps.modules.quiz.entity.ExerciseResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.List;

@Repository
public interface ExerciseResultRepository extends JpaRepository<ExerciseResult, Long> {
    List<ExerciseResult> findByUserIdAndExerciseIdOrderBySubmittedDateDesc(Long userId, Long exerciseId);

    /** Lần nộp gần nhất của học viên cho một bài tập (chỉ lấy 1 dòng). */
    java.util.Optional<ExerciseResult> findFirstByUserIdAndExerciseIdOrderBySubmittedDateDescExerciseResultIdDesc(
            Long userId, Long exerciseId);
    long countByExerciseIdAndUserId(Long exerciseId, Long userId);

    /**
     * Lấy kết quả các bài quiz học viên đã làm trong tuần (từ mốc since trở lại đây) kèm kỹ năng của bài học.
     */
    @Query("""
            SELECT er, l.skillType, l.title
            FROM ExerciseResult er
            JOIN Exercise ex ON er.exerciseId = ex.exerciseId
            JOIN Lesson l ON ex.lessonId = l.id
            WHERE er.userId = :userId
              AND er.submittedDate >= :since
              AND (:courseId IS NULL OR l.course.id = :courseId)
            ORDER BY er.submittedDate DESC
            """)
    List<Object[]> findWeeklyQuizResultsWithSkill(@Param("userId") Long userId,
                                                  @Param("courseId") Long courseId,
                                                  @Param("since") ZonedDateTime since);

    /**
     * Lấy danh sách câu hỏi học viên làm sai trong các bài quiz 7 ngày qua để ôn lại và làm đầu vào cho AI Semantic.
     */
    @Query("""
            SELECT q.id, q.content, l.id, l.title, l.skillType
            FROM ExerciseResultDetail erd
            JOIN ExerciseResult er ON erd.exerciseResultId = er.exerciseResultId
            JOIN Exercise ex ON er.exerciseId = ex.exerciseId
            JOIN Lesson l ON ex.lessonId = l.id
            JOIN com.jeps.modules.question.entity.Question q ON erd.questionId = q.id
            WHERE er.userId = :userId
              AND er.submittedDate >= :since
              AND erd.isCorrect = false
              AND (:courseId IS NULL OR l.course.id = :courseId)
            ORDER BY er.submittedDate DESC
            """)
    List<Object[]> findWeeklyWrongQuizQuestions(@Param("userId") Long userId,
                                                @Param("courseId") Long courseId,
                                                @Param("since") ZonedDateTime since);

    /**
     * Lấy tập ID các câu hỏi học viên đã từng làm trong Quiz để ưu tiên chọn câu mới chưa từng làm từ kho.
     */
    @Query("""
            SELECT DISTINCT erd.questionId
            FROM ExerciseResultDetail erd
            JOIN ExerciseResult er ON erd.exerciseResultId = er.exerciseResultId
            WHERE er.userId = :userId
              AND erd.questionId IS NOT NULL
            """)
    java.util.Set<Long> findAttemptedQuestionIdsByUser(@Param("userId") Long userId);

    boolean existsByUserIdAndExerciseIdAndResultStatus(Long userId, Long exerciseId, String resultStatus);
}
