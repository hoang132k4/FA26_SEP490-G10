package com.jeps.modules.quiz.repository;

import com.jeps.modules.quiz.dto.QuizQuestionRow;
import com.jeps.modules.quiz.dto.LessonOption;
import com.jeps.modules.quiz.dto.QuizOption;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
public class ManagerQuizRepository {

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedJdbc;

    public ManagerQuizRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    private static final String SEARCH_FROM_WHERE = """
            FROM quizzes e
            LEFT JOIN lessons l ON l.lesson_id = e.lesson_id
            LEFT JOIN courses c ON c.course_id = l.course_id
            WHERE (? = '' OR LOWER(e.quiz_title) LIKE LOWER(?))
              AND (? = '' OR c.level = ?)
              AND (? = '' OR l.section_name = ?)
              AND (? = '' OR UPPER(e.status) = UPPER(?))
            """;

    public List<QuizOption> search(String search, String level, String section, String status, int limit, long offset) {
        return jdbcTemplate.query("""
                SELECT e.quiz_id, e.lesson_id, l.title AS lesson_title, e.quiz_title,
                       e.total_questions, e.passing_score, e.status,
                       (SELECT COUNT(*) FROM quiz_questions eq JOIN questions q ON q.id = eq.question_id
                        WHERE eq.quiz_id = e.quiz_id AND UPPER(COALESCE(q.question_type, '')) <> 'PASSAGE') AS linked_question_count
                """ + SEARCH_FROM_WHERE + " ORDER BY e.quiz_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> mapQuiz(rs.getLong("quiz_id"), rs.getLong("lesson_id"),
                        rs.getString("lesson_title"), rs.getString("quiz_title"),
                        rs.getInt("total_questions"), rs.getInt("passing_score"),
                        rs.getString("status"), rs.getLong("linked_question_count")),
                search, "%" + search + "%", level, level, section, section, status, status, limit, offset);
    }

    public long countSearch(String search, String level, String section, String status) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) " + SEARCH_FROM_WHERE, Long.class,
                search, "%" + search + "%", level, level, section, section, status, status);
    }

    public Map<String, List<String>> findLevelSections() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT c.level AS jlpt_level, l.section_name, MIN(l.order_index) AS first_order
                FROM lessons l JOIN courses c ON c.course_id = l.course_id
                WHERE c.level IS NOT NULL AND c.level <> ''
                GROUP BY c.level, l.section_name
                ORDER BY c.level DESC, first_order
                """, rs -> {
            List<String> sections = result.computeIfAbsent(rs.getString("jlpt_level"), k -> new ArrayList<>());
            String section = rs.getString("section_name");
            if (section != null && !section.isBlank()) sections.add(section);
        });
        return result;
    }

    public Optional<QuizOption> findById(long id) {
        return jdbcTemplate.query("""
                SELECT e.quiz_id, e.lesson_id, l.title AS lesson_title, e.quiz_title,
                       e.total_questions, e.passing_score, e.status,
                       COUNT(CASE WHEN UPPER(COALESCE(q.question_type, '')) <> 'PASSAGE' THEN eq.question_id END) AS linked_question_count
                FROM quizzes e
                LEFT JOIN lessons l ON l.lesson_id = e.lesson_id
                LEFT JOIN quiz_questions eq ON eq.quiz_id = e.quiz_id
                LEFT JOIN questions q ON q.id = eq.question_id
                WHERE e.quiz_id = ?
                GROUP BY e.quiz_id, e.lesson_id, l.title, e.quiz_title,
                         e.total_questions, e.passing_score, e.status
                """, (rs, row) -> mapQuiz(rs.getLong("quiz_id"), rs.getLong("lesson_id"),
                        rs.getString("lesson_title"), rs.getString("quiz_title"),
                        rs.getInt("total_questions"), rs.getInt("passing_score"),
                        rs.getString("status"), rs.getLong("linked_question_count")), id).stream().findFirst();
    }

    private static final String REGULAR_LESSON = """
            l.exam_id IS NULL
            AND UPPER(COALESCE(l.skill_type, '')) <> 'EXAM'
            AND UPPER(COALESCE(l.lesson_type, '')) <> 'EXAM'
            """;

    public List<LessonOption> findLessons() {
        return jdbcTemplate.query("""
                SELECT l.lesson_id, l.title AS lesson_title, l.section_name, c.title AS course_title, c.level AS jlpt_level
                FROM lessons l LEFT JOIN courses c ON c.course_id = l.course_id
                WHERE %s
                ORDER BY c.level DESC, c.course_id, l.order_index, l.lesson_id
                """.formatted(REGULAR_LESSON),
                (rs, row) -> {
                    String section = rs.getString("section_name");
                    String course = rs.getString("course_title");
                    String scope = section != null && !section.isBlank() ? section
                            : course != null ? course : "Khác";
                    String level = rs.getString("jlpt_level");
                    String group = level == null || level.isBlank() ? scope : level + " · " + scope;
                    return new LessonOption(rs.getLong("lesson_id"), rs.getString("lesson_title"), group);
                });
    }

    public boolean lessonExists(long lessonId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM lessons l WHERE l.lesson_id = ? AND " + REGULAR_LESSON + ")", Boolean.class, lessonId));
    }

    /** quizzes.lesson_id is UNIQUE in the database. */
    public boolean lessonHasOtherQuiz(long lessonId, Long excludeQuizId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM quizzes WHERE lesson_id = ? AND quiz_id <> ?)",
                Boolean.class, lessonId, excludeQuizId == null ? -1L : excludeQuizId));
    }

    public long count() { return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM quizzes", Long.class); }

    public record StatusCheck(String status, long linked, boolean hasInactive) {}

    public Map<Long, StatusCheck> findStatusChecks(Set<Long> ids, boolean publishing) {
        String sql = publishing ? """
                SELECT z.quiz_id, z.status, COUNT(CASE WHEN UPPER(COALESCE(q.question_type, '')) <> 'PASSAGE' THEN qq.question_id END) AS linked,
                       COUNT(CASE WHEN q.status <> 'ACTIVE' THEN 1 END) AS inactive
                FROM quizzes z
                LEFT JOIN quiz_questions qq ON qq.quiz_id = z.quiz_id
                LEFT JOIN questions q ON q.id = qq.question_id
                WHERE z.quiz_id IN (:ids)
                GROUP BY z.quiz_id, z.status
                """ : "SELECT quiz_id, status, 0 AS linked, 0 AS inactive FROM quizzes WHERE quiz_id IN (:ids)";
        Map<Long, StatusCheck> checks = new LinkedHashMap<>();
        namedJdbc.query(sql, Map.of("ids", ids), rs -> {
            checks.put(rs.getLong("quiz_id"), new StatusCheck(rs.getString("status"),
                    rs.getLong("linked"), rs.getLong("inactive") > 0));
        });
        return checks;
    }

    public int updateStatuses(List<Long> ids, String status) {
        if (ids.isEmpty()) return 0;
        return namedJdbc.update("UPDATE quizzes SET status = :status WHERE quiz_id IN (:ids)",
                Map.of("ids", ids, "status", status));
    }

    public int updateStatus(long id, String status) {
        return jdbcTemplate.update("UPDATE quizzes SET status = ? WHERE quiz_id = ?", status, id);
    }

    public void insert(long lessonId, String title, int passingScore, String status) {
        jdbcTemplate.update(
                "INSERT INTO quizzes (lesson_id, quiz_title, total_questions, passing_score, status) VALUES (?, ?, 0, ?, ?)",
                lessonId, title, passingScore, status);
    }

    public int update(long id, long lessonId, String title, int passingScore, String status) {
        return jdbcTemplate.update("""
                UPDATE quizzes SET lesson_id = ?, quiz_title = ?, passing_score = ?, status = ?
                WHERE quiz_id = ?
                """, lessonId, title, passingScore, status, id);
    }

    public void syncTotalQuestions(long quizId) {
        jdbcTemplate.update("""
                UPDATE quizzes
                SET total_questions = (SELECT COUNT(*) FROM quiz_questions qq JOIN questions q ON q.id = qq.question_id WHERE qq.quiz_id = ? AND UPPER(COALESCE(q.question_type, '')) <> 'PASSAGE')
                WHERE quiz_id = ?
                """, quizId, quizId);
    }

    // ── Quiz-Question linkage ──

    public List<QuizQuestionRow> findQuizQuestions(long quizId) {
        return jdbcTemplate.query("""
                SELECT q.id, q.content, q.question_type, q.jlpt_level, q.skill_type,
                       q.options, q.answer_key, q.parent_id, q.audio_url
                FROM quiz_questions eq
                JOIN questions q ON q.id = eq.question_id
                WHERE eq.quiz_id = ?
                ORDER BY eq.question_order, eq.question_id
                """, (rs, row) -> new QuizQuestionRow(
                        rs.getLong("id"), rs.getString("content"), rs.getString("question_type"),
                        rs.getString("jlpt_level"), rs.getString("skill_type"),
                        rs.getString("options"), rs.getString("answer_key"),
                        rs.getObject("parent_id") != null ? rs.getLong("parent_id") : null,
                        rs.getString("audio_url")),
                quizId);
    }

    public List<Long> findInactiveQuestionIds(long quizId) {
        return jdbcTemplate.queryForList("""
                SELECT q.id FROM quiz_questions eq
                JOIN questions q ON q.id = eq.question_id
                WHERE eq.quiz_id = ? AND q.status <> 'ACTIVE'
                ORDER BY q.id
                """, Long.class, quizId);
    }

    public long countQuizQuestions(long quizId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM quiz_questions qq JOIN questions q ON q.id = qq.question_id WHERE qq.quiz_id = ? AND UPPER(COALESCE(q.question_type, '')) <> 'PASSAGE'", Long.class, quizId);
    }

    private static final String AVAILABLE_QUESTIONS_WHERE = """
            WHERE q.status = 'ACTIVE'
              AND q.parent_id IS NULL
              AND q.id NOT IN (SELECT eq.question_id FROM quiz_questions eq WHERE eq.quiz_id = ?)
              AND (? = '' OR q.jlpt_level = ?)
              AND (? = '' OR q.skill_type = ?)
            """;

    public List<QuizQuestionRow> findAvailableQuestions(long quizId, String jlptLevel, String skillType,
                                                            int limit, long offset) {
        return jdbcTemplate.query("""
                        SELECT q.id, q.content, q.question_type, q.jlpt_level, q.skill_type,
                               q.options, q.answer_key, q.parent_id, q.audio_url
                        FROM questions q
                        """ + AVAILABLE_QUESTIONS_WHERE + " ORDER BY q.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new QuizQuestionRow(
                        rs.getLong("id"), rs.getString("content"), rs.getString("question_type"),
                        rs.getString("jlpt_level"), rs.getString("skill_type"),
                        rs.getString("options"), rs.getString("answer_key"),
                        rs.getObject("parent_id") != null ? rs.getLong("parent_id") : null,
                        rs.getString("audio_url")),
                quizId, jlptLevel, jlptLevel, skillType, skillType, limit, offset);
    }

    public long countAvailableQuestions(long quizId, String jlptLevel, String skillType) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM questions q " + AVAILABLE_QUESTIONS_WHERE,
                Long.class, quizId, jlptLevel, jlptLevel, skillType, skillType);
    }

    /** Câu đơn ACTIVE chưa có trong quiz; bỏ qua bài đọc/nghe dạng PASSAGE vì quiz chưa hiển thị được câu con. */
    public List<Long> findGeneratableQuestionIds(long quizId, String jlptLevel, String skillType) {
        return jdbcTemplate.queryForList("""
                SELECT q.id FROM questions q
                WHERE q.status = 'ACTIVE'
                  AND q.parent_id IS NULL
                  AND q.question_type <> 'PASSAGE'
                  AND q.jlpt_level = ?
                  AND q.skill_type = ?
                  AND q.id NOT IN (SELECT eq.question_id FROM quiz_questions eq WHERE eq.quiz_id = ?)
                """, Long.class, jlptLevel, skillType, quizId);
    }

    /** Existing ids already linked to the quiz, checked in one query. */
    public Set<Long> findLinkedQuestionIds(long quizId, Collection<Long> questionIds) {
        return new HashSet<>(namedJdbc.queryForList(
                "SELECT question_id FROM quiz_questions WHERE quiz_id = :quizId AND question_id IN (:ids)",
                Map.of("quizId", quizId, "ids", questionIds), Long.class));
    }

    /** Appends the questions after the quiz's current last order in one JDBC batch. */
    public void insertQuizQuestions(long quizId, List<Long> questionIds) {
        int maxOrder = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(question_order), 0) FROM quiz_questions WHERE quiz_id = ?",
                Integer.class, quizId);
        List<Object[]> rows = new ArrayList<>();
        for (Long questionId : questionIds) {
            rows.add(new Object[]{quizId, questionId, ++maxOrder});
        }
        jdbcTemplate.batchUpdate(
                "INSERT INTO quiz_questions (quiz_id, question_id, question_order) VALUES (?, ?, ?)", rows);
    }

    public int deleteQuizQuestions(long quizId, List<Long> questionIds) {
        if (questionIds.isEmpty()) return 0;
        return namedJdbc.update("DELETE FROM quiz_questions WHERE quiz_id = :quizId AND question_id IN (:ids)",
                Map.of("quizId", quizId, "ids", questionIds));
    }

    public int deleteQuizQuestion(long quizId, long questionId) {
        return jdbcTemplate.update("DELETE FROM quiz_questions WHERE quiz_id = ? AND question_id = ?",
                quizId, questionId);
    }

    public record QuestionCheck(long id, String status, String questionType, Long parentId) {}

    /** Status and type of every requested question that exists, keyed by id. */
    public Map<Long, QuestionCheck> findQuestionChecks(Collection<Long> questionIds) {
        Map<Long, QuestionCheck> result = new HashMap<>();
        namedJdbc.query("SELECT id, status, question_type, parent_id FROM questions WHERE id IN (:ids)",
                Map.of("ids", questionIds), rs -> {
                    long id = rs.getLong("id");
                    Long parentId = rs.getObject("parent_id") != null ? rs.getLong("parent_id") : null;
                    result.put(id, new QuestionCheck(id, rs.getString("status"), rs.getString("question_type"), parentId));
                });
        return result;
    }

    public List<Long> findActiveChildIds(Collection<Long> passageIds) {
        return namedJdbc.queryForList(
                "SELECT q.id FROM questions q WHERE q.parent_id IN (:ids) AND q.status = 'ACTIVE' ORDER BY q.id",
                Map.of("ids", passageIds), Long.class);
    }

    public List<Long> findLinkedChildIds(long quizId, long passageId) {
        return jdbcTemplate.queryForList("""
                SELECT eq.question_id FROM quiz_questions eq
                JOIN questions q ON q.id = eq.question_id
                WHERE eq.quiz_id = ? AND q.parent_id = ?
                ORDER BY eq.question_id
                """, Long.class, quizId, passageId);
    }

    private QuizOption mapQuiz(long id, long lessonId, String lessonTitle, String title,
                               int totalQuestions, int passingScore, String status, long linkedQuestionCount) {
        return new QuizOption(id, lessonId, lessonTitle, title, totalQuestions, passingScore, status, linkedQuestionCount);
    }
}
