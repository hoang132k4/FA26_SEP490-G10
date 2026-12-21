package com.jeps.modules.exam.repository;

import com.jeps.modules.exam.entity.ExamQuestion;
import com.jeps.modules.exam.entity.ExamQuestionId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ExamQuestionRepository extends JpaRepository<ExamQuestion, ExamQuestionId> {

    @Query("""
            select eq from ExamQuestion eq
            join fetch eq.question
            where eq.id.examId = :examId
            order by eq.section, eq.orderIndex
            """)
    List<ExamQuestion> findByExamIdWithQuestion(@Param("examId") Long examId);

    @Query("select count(eq) from ExamQuestion eq where eq.id.examId = :examId")
    long countByExamId(@Param("examId") Long examId);

    @Query("select count(eq) from ExamQuestion eq where eq.id.examId = :examId and eq.section = :section")
    long countByExamIdAndSection(@Param("examId") Long examId, @Param("section") String section);

    @Query("select eq.section, count(eq) from ExamQuestion eq where eq.id.examId = :examId group by eq.section")
    List<Object[]> countPerSection(@Param("examId") Long examId);

    @Query("select coalesce(max(eq.orderIndex), 0) from ExamQuestion eq where eq.id.examId = :examId and eq.section = :section")
    int maxOrderIndex(@Param("examId") Long examId, @Param("section") String section);

    void deleteAllByIdExamId(Long examId);

    @Query("select eq.id.questionId from ExamQuestion eq where eq.id.examId = :examId and eq.id.questionId in :ids")
    List<Long> findLinkedQuestionIds(@Param("examId") Long examId, @Param("ids") Collection<Long> ids);

    interface PublicationCheck {
        Long getId();
        String getStatus();
        String getAudioUrl();
    }

    // Same fallback as JdbcLearnerQuestionReader. Check stored IDs without selecting audio_data.
    @Query(value = """
            SELECT item.id, item.status,
                   CASE WHEN item.url LIKE '/audio/questions/%' AND NOT EXISTS (
                       SELECT 1 FROM question_audio_files a
                       WHERE a.id = lower(substring(item.url, length('/audio/questions/') + 1))
                   ) THEN NULL ELSE item.url END AS "audioUrl"
            FROM (
                SELECT q.id, q.status, coalesce(nullif(trim(q.audio_url), ''), p.audio_url) AS url
                FROM exam_questions eq
                JOIN questions q ON q.id = eq.question_id
                LEFT JOIN questions p ON p.id = q.parent_id
                WHERE eq.exam_id = :examId AND (q.status IS NULL OR q.status <> 'ACTIVE'
                    OR eq.section = 'LISTENING' OR q.skill_type = 'LISTENING')
            ) item
            ORDER BY item.id
            """, nativeQuery = true)
    List<PublicationCheck> findPublicationChecks(@Param("examId") Long examId);

    @Query("""
            select eq from ExamQuestion eq
            where eq.id.examId = :examId and eq.section = :section
            order by eq.orderIndex
            """)
    List<ExamQuestion> findByExamIdAndSectionOrdered(@Param("examId") Long examId, @Param("section") String section);
}
