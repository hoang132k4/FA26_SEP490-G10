package com.jeps.modules.question.repository;

import com.jeps.modules.question.entity.Question;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;

@Repository
public interface QuestionRepository extends JpaRepository<Question, Long> {

    @Query("""
            select q.id from Question q
            where q.status = 'ACTIVE' and upper(q.jlptLevel) = upper(:level)
              and q.parentId is null and (q.questionType is null or upper(q.questionType) <> 'PASSAGE')
            order by q.id
            """)
    List<Long> findBattleCandidateIds(@Param("level") String level);

    interface ImportedKey {
        Long getId();
        String getContent();
        String getQuestionType();
        String getJlptLevel();
        String getSkillType();
        Long getParentId();
    }

    @Query("""
            select q.id as id, lower(trim(q.content)) as content, q.questionType as questionType,
                   coalesce(q.jlptLevel, '') as jlptLevel, coalesce(q.skillType, '') as skillType,
                   q.parentId as parentId
            from Question q where lower(trim(q.content)) in :contents
            """)
    List<ImportedKey> findImportedKeys(@Param("contents") Set<String> contents);

    @Query("""
            select q from Question q
            where (:search = '' or lower(q.content) like lower(concat('%', :search, '%')))
              and (:questionType = '' or q.questionType = :questionType)
              and (:jlptLevel = '' or q.jlptLevel = :jlptLevel)
              and (:skillType = '' or q.skillType = :skillType)
              and (:status = '' or q.status = :status)
              and (q.parentId is null)
            order by q.id desc
            """)
    Page<Question> searchForManager(@Param("search") String search,
                                    @Param("questionType") String questionType,
                                    @Param("jlptLevel") String jlptLevel,
                                    @Param("skillType") String skillType,
                                    @Param("status") String status,
                                    Pageable pageable);

    @Query("""
            select q.id from Question q
            where (:search = '' or lower(q.content) like lower(concat('%', :search, '%')))
              and (:questionType = '' or q.questionType = :questionType)
              and (:jlptLevel = '' or q.jlptLevel = :jlptLevel)
              and (:skillType = '' or q.skillType = :skillType)
              and (:status = '' or q.status = :status)
              and (q.parentId is null)
            order by q.id desc
            """)
    List<Long> searchIdsForManager(@Param("search") String search,
                                   @Param("questionType") String questionType,
                                   @Param("jlptLevel") String jlptLevel,
                                   @Param("skillType") String skillType,
                                   @Param("status") String status);

    @Query("select distinct q.category from Question q where q.category is not null and q.category <> '' order by q.category")
    List<String> findDistinctCategories();

    List<Question> findByParentIdOrderById(Long parentId);
    List<Question> findByStatusOrderByIdAsc(String status);

    @Query("select count(q) from Question q where q.parentId is null")
    long countTopLevel();

    @Query("""
            select q from Question q
            where q.status = 'ACTIVE'
              and q.questionType <> 'PASSAGE'
              and (:jlptLevel = '' or q.jlptLevel = :jlptLevel)
              and (:skillType = '' or q.skillType = :skillType)
              and q.id not in (select eq.id.questionId from ExamQuestion eq where eq.id.examId = :examId)
            order by q.id desc
            """)
    List<Question> findAvailableForExam(@Param("examId") Long examId,
                                        @Param("jlptLevel") String jlptLevel,
                                        @Param("skillType") String skillType);

    @Query("""
            select q from Question q
            where q.status = 'ACTIVE'
              and q.questionType <> 'PASSAGE'
              and (:jlptLevel = '' or q.jlptLevel = :jlptLevel)
              and (:skillType = '' or q.skillType = :skillType)
              and q.id not in (select eq.id.questionId from ExamQuestion eq where eq.id.examId = :examId)
            order by q.id desc
            """)
    Page<Question> findAvailableForExam(@Param("examId") Long examId,
                                        @Param("jlptLevel") String jlptLevel,
                                        @Param("skillType") String skillType,
                                        Pageable pageable);

    // ── Usage stats ──

    @Query(value = "SELECT COUNT(*) FROM exam_questions WHERE question_id = :questionId", nativeQuery = true)
    long countExamUsages(@Param("questionId") Long questionId);

    @Query(value = "SELECT COUNT(*) FROM quiz_questions WHERE question_id = :questionId", nativeQuery = true)
    long countQuizUsages(@Param("questionId") Long questionId);

    @Query(value = """
            SELECT COUNT(*) FROM exam_questions eq
            JOIN exams e ON e.exam_id = eq.exam_id
            WHERE eq.question_id = :questionId AND UPPER(e.status) IN ('PUBLISHED', 'ACTIVE')
            """, nativeQuery = true)
    long countActiveExamUsages(@Param("questionId") Long questionId);

    @Query(value = """
            SELECT COUNT(*) FROM quiz_questions eq
            JOIN quizzes e ON e.quiz_id = eq.quiz_id
            WHERE eq.question_id = :questionId AND UPPER(e.status) = 'PUBLISHED'
            """, nativeQuery = true)
    long countActiveQuizUsages(@Param("questionId") Long questionId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM exam_questions WHERE question_id = :questionId UNION SELECT 1 FROM quiz_questions WHERE question_id = :questionId)", nativeQuery = true)
    boolean isUsedAnywhere(@Param("questionId") Long questionId);

    @Query(value = "SELECT question_id, COUNT(*) FROM exam_questions WHERE question_id IN (:ids) GROUP BY question_id", nativeQuery = true)
    List<Object[]> batchCountExamUsages(@Param("ids") List<Long> ids);

    @Query(value = "SELECT question_id, COUNT(*) FROM quiz_questions WHERE question_id IN (:ids) GROUP BY question_id", nativeQuery = true)
    List<Object[]> batchCountQuizUsages(@Param("ids") List<Long> ids);

    @Query(value = "SELECT parent_id, COUNT(*) FROM questions WHERE parent_id IN (:ids) GROUP BY parent_id", nativeQuery = true)
    List<Object[]> batchCountChildren(@Param("ids") List<Long> ids);

    long countByIdIn(List<Long> ids);

    @Query(value = """
            SELECT id FROM questions
            WHERE id IN (:ids) AND (jlpt_level IS NULL OR jlpt_level = '' OR skill_type IS NULL OR skill_type = ''
              OR (skill_type = 'LISTENING' AND (audio_url IS NULL OR BTRIM(audio_url) = '')))
            """, nativeQuery = true)
    List<Long> findIdsWithIncompleteInfo(@Param("ids") List<Long> ids);

    @Query(value = """
            SELECT q.id FROM questions q
            WHERE q.id IN (:ids) AND q.question_type = 'PASSAGE'
              AND NOT EXISTS (SELECT 1 FROM questions child WHERE child.parent_id = q.id)
            """, nativeQuery = true)
    List<Long> findPassageIdsWithoutChildren(@Param("ids") List<Long> ids);

    @Query(value = """
            SELECT id FROM questions
            WHERE id IN (:ids) AND question_type <> 'PASSAGE'
              AND (options IS NULL OR options = '[]' OR answer_key IS NULL OR answer_key = '[]')
            """, nativeQuery = true)
    List<Long> findIdsWithMissingAnswers(@Param("ids") List<Long> ids);

    @Query(value = """
            SELECT eq.question_id FROM exam_questions eq
            JOIN exams e ON e.exam_id = eq.exam_id
            WHERE eq.question_id IN (:ids) AND UPPER(e.status) IN ('PUBLISHED', 'ACTIVE')
            GROUP BY eq.question_id
            """, nativeQuery = true)
    List<Long> findIdsUsedInActiveExams(@Param("ids") List<Long> ids);

    @Query(value = """
            SELECT eq.question_id FROM quiz_questions eq
            JOIN quizzes e ON e.quiz_id = eq.quiz_id
            WHERE eq.question_id IN (:ids) AND UPPER(e.status) = 'PUBLISHED'
            GROUP BY eq.question_id
            """, nativeQuery = true)
    List<Long> findIdsUsedInActiveQuizzes(@Param("ids") List<Long> ids);

    @Modifying
    @Query("UPDATE Question q SET q.status = :status WHERE q.id IN :ids")
    int bulkSetStatus(@Param("ids") List<Long> ids, @Param("status") String status);

    @Modifying
    @Query("UPDATE Question q SET q.status = :status WHERE q.parentId IN :parentIds")
    int bulkSetStatusByParentIds(@Param("parentIds") List<Long> parentIds, @Param("status") String status);

    @Modifying
    @Query("""
            UPDATE Question q SET q.audioUrl = :audioUrl
            WHERE q.parentId = :parentId AND (q.audioUrl IS NULL OR q.audioUrl = '' OR q.audioUrl = :oldAudioUrl)
            """)
    int copyAudioToChildren(@Param("parentId") Long parentId, @Param("audioUrl") String audioUrl,
                            @Param("oldAudioUrl") String oldAudioUrl);

    @Query("SELECT q.id FROM Question q WHERE q.parentId IN :parentIds")
    List<Long> findChildIdsByParentIds(@Param("parentIds") List<Long> parentIds);

    @Query("SELECT DISTINCT q.parentId FROM Question q WHERE q.id IN :childIds AND q.parentId IS NOT NULL")
    Set<Long> findParentIdsOfChildren(@Param("childIds") List<Long> childIds);

    @Query("SELECT q FROM Question q WHERE q.skillType = 'LISTENING' AND q.parentId IS NULL AND (q.audioUrl IS NULL OR q.audioUrl = '')")
    List<Question> findListeningWithoutAudio();
}
