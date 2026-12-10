package com.jeps.modules.quiz.repository;

import com.jeps.modules.quiz.entity.QuizResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.List;

@Repository
public interface QuizResultRepository extends JpaRepository<QuizResult, Long> {
    List<QuizResult> findByUserIdAndQuizIdOrderBySubmittedDateDesc(Long userId, Long quizId);

    java.util.Optional<QuizResult> findFirstByUserIdAndQuizIdOrderBySubmittedDateDescQuizResultIdDesc(
            Long userId, Long quizId);
    long countByQuizIdAndUserId(Long quizId, Long userId);

    @Query("""
            SELECT er, l.skillType, l.title
            FROM QuizResult er
            JOIN Quiz ex ON er.quizId = ex.quizId
            JOIN Lesson l ON ex.lessonId = l.id
            WHERE er.userId = :userId
              AND er.submittedDate >= :since
              AND (:courseId IS NULL OR l.course.id = :courseId)
            ORDER BY er.submittedDate DESC
            """)
    List<Object[]> findWeeklyQuizResultsWithSkill(@Param("userId") Long userId,
                                                  @Param("courseId") Long courseId,
                                                  @Param("since") ZonedDateTime since);

    @Query("""
            SELECT q.id, q.content, l.id, l.title, l.skillType
            FROM QuizResultDetail erd
            JOIN QuizResult er ON erd.quizResultId = er.quizResultId
            JOIN Quiz ex ON er.quizId = ex.quizId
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

    @Query("""
            SELECT DISTINCT erd.questionId
            FROM QuizResultDetail erd
            JOIN QuizResult er ON erd.quizResultId = er.quizResultId
            WHERE er.userId = :userId
              AND erd.questionId IS NOT NULL
            """)
    java.util.Set<Long> findAttemptedQuestionIdsByUser(@Param("userId") Long userId);

    boolean existsByUserIdAndQuizIdAndResultStatus(Long userId, Long quizId, String resultStatus);
}
