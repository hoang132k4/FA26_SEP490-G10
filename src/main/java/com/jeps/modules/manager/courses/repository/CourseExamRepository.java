package com.jeps.modules.manager.courses.repository;

import com.jeps.modules.exam.service.JlptExamStructure;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Đọc/ghi đề thi giữa kỳ (MIDTERM) và cuối kỳ (FINAL) gắn với một khóa học (exams.course_id).
 * Mỗi khóa học có tối đa một đề mỗi loại; bài thi trong khóa là bài học trỏ tới đề qua lessons.exam_id.
 */
@Repository
public class CourseExamRepository {

    public static final String MIDTERM = "MIDTERM";
    public static final String FINAL = "FINAL";

    /** Thông tin tóm tắt một đề thi của khóa học. */
    public record CourseExam(long examId, String examType, String title, String status, long questionCount) {

        /** Đề đã xuất bản (học viên làm được). */
        public boolean isPublished() {
            String value = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
            return "PUBLISHED".equals(value) || "ACTIVE".equals(value);
        }

        /** Là đề giữa kỳ. */
        public boolean isMidterm() {
            return MIDTERM.equalsIgnoreCase(examType);
        }

        /** Là đề cuối kỳ. */
        public boolean isFinal() {
            return FINAL.equalsIgnoreCase(examType);
        }
    }

    private final JdbcTemplate jdbcTemplate;

    public CourseExamRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Tạo đề nháp (DRAFT, chưa có câu hỏi) cho khóa học, cấu trúc mặc định theo cấp độ JLPT; trả về exam_id.
     */
    public long insertDraftExam(long courseId, String examType, String title, String level, String description) {
        JlptExamStructure jlpt = JlptExamStructure.of(level);
        Long examId = jdbcTemplate.queryForObject("""
                        INSERT INTO exams (exam_title, exam_type, jlpt_level, duration_minutes, total_points,
                                           total_questions, language_questions, reading_questions, listening_questions,
                                           passing_score, status, description, course_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?)
                        RETURNING exam_id
                        """, Long.class,
                title, examType, jlpt.level(), jlpt.durationMinutes(), JlptExamStructure.TOTAL_SCORE,
                jlpt.totalQuestions(), jlpt.languageQuestions(), jlpt.readingQuestions(), jlpt.listeningQuestions(),
                jlpt.passingScore(), description, courseId);
        if (examId == null) {
            throw new IllegalStateException("Không lấy được mã đề thi vừa tạo.");
        }
        return examId;
    }

    /**
     * Đề thi loại examType (MIDTERM/FINAL) của khóa học; nếu có nhiều đề (dữ liệu cũ) lấy đề tạo sớm nhất.
     */
    public Optional<Long> findExamId(long courseId, String examType) {
        return jdbcTemplate.queryForList(
                        "SELECT exam_id FROM exams WHERE course_id = ? AND UPPER(exam_type) = ? ORDER BY exam_id LIMIT 1",
                        Long.class, courseId, examType.toUpperCase(Locale.ROOT))
                .stream().findFirst();
    }

    /**
     * Đề thi đã có học viên nộp bài (có dòng trong exam_results) chưa.
     */
    public boolean hasResults(long examId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exam_results WHERE exam_id = ?", Integer.class, examId);
        return count != null && count > 0;
    }

    /**
     * Các đề thi được bài học của khóa học trỏ tới (lessons.exam_id), kèm số câu hỏi đã gắn; khóa là exam_id.
     */
    public Map<Long, CourseExam> findLinkedExams(long courseId) {
        Map<Long, CourseExam> exams = new LinkedHashMap<>();
        List<CourseExam> rows = jdbcTemplate.query("""
                        SELECT e.exam_id, e.exam_type, e.exam_title, e.status,
                               (SELECT COUNT(*) FROM exam_questions eq WHERE eq.exam_id = e.exam_id) AS question_count
                        FROM exams e
                        WHERE e.exam_id IN (SELECT l.exam_id FROM lessons l WHERE l.course_id = ? AND l.exam_id IS NOT NULL)
                        ORDER BY e.exam_id
                        """,
                (rs, row) -> new CourseExam(rs.getLong("exam_id"), rs.getString("exam_type"),
                        rs.getString("exam_title"), rs.getString("status"), rs.getLong("question_count")),
                courseId);
        rows.forEach(exam -> exams.put(exam.examId(), exam));
        return exams;
    }
}
