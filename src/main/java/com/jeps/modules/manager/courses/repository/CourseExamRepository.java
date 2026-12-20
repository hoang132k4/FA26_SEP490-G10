package com.jeps.modules.manager.courses.repository;

import com.jeps.common.constants.ExamStatusEnum;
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

        public String statusLabel() {
            return ExamStatusEnum.label(status);
        }

        /** Đề đã xuất bản (học viên làm được). */
        public boolean isPublished() {
            String value = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
            return ExamStatusEnum.isPublished(value);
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

    public List<CourseExam> findAvailableExams(String level, String type) {
        return jdbcTemplate.query("""
                SELECT e.exam_id, e.exam_type, e.exam_title, e.status,
                       (SELECT COUNT(*) FROM exam_questions q WHERE q.exam_id = e.exam_id) AS question_count
                FROM exams e
                WHERE UPPER(e.exam_type) = ? AND UPPER(e.jlpt_level) = UPPER(?)
                  AND e.course_id IS NULL
                ORDER BY e.exam_id
                """, (rs, row) -> new CourseExam(rs.getLong("exam_id"), rs.getString("exam_type"),
                rs.getString("exam_title"), rs.getString("status"), rs.getLong("question_count")), type, level);
    }

    public List<Long> linkedCourseIds(long examId) {
        return jdbcTemplate.queryForList("""
                SELECT course_id FROM exams WHERE exam_id = ? AND course_id IS NOT NULL
                UNION SELECT course_id FROM lessons WHERE exam_id = ? AND course_id IS NOT NULL
                """, Long.class, examId, examId);
    }

    public int unassignExam(long examId, long courseId) {
        return jdbcTemplate.update("UPDATE exams SET course_id = NULL WHERE exam_id = ? AND course_id = ?",
                examId, courseId);
    }

    public int assignExamToCourse(long examId, long courseId, String level, String type) {
        return jdbcTemplate.update("""
                UPDATE exams SET course_id = ?
                WHERE exam_id = ? AND course_id IS NULL
                  AND UPPER(jlpt_level) = UPPER(?) AND UPPER(exam_type) = ?
                  AND NOT EXISTS (SELECT 1 FROM exams assigned
                                  WHERE assigned.course_id = ? AND UPPER(assigned.exam_type) = ?)
                """, courseId, examId, level, type, courseId, type);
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

    /** Đề đã gắn theo khóa hoặc theo bài học, kể cả khi thiếu một phía liên kết. */
    public Map<Long, CourseExam> findLinkedExams(long courseId) {
        Map<Long, CourseExam> exams = new LinkedHashMap<>();
        List<CourseExam> rows = jdbcTemplate.query("""
                        SELECT e.exam_id, e.exam_type, e.exam_title, e.status,
                               (SELECT COUNT(*) FROM exam_questions eq WHERE eq.exam_id = e.exam_id) AS question_count
                        FROM exams e
                        WHERE (e.course_id = ? AND UPPER(e.exam_type) IN ('MIDTERM', 'FINAL'))
                           OR e.exam_id IN (SELECT l.exam_id FROM lessons l WHERE l.course_id = ? AND l.exam_id IS NOT NULL)
                        ORDER BY e.exam_id
                        """,
                (rs, row) -> new CourseExam(rs.getLong("exam_id"), rs.getString("exam_type"),
                        rs.getString("exam_title"), rs.getString("status"), rs.getLong("question_count")),
                courseId, courseId);
        rows.forEach(exam -> exams.put(exam.examId(), exam));
        return exams;
    }
}
