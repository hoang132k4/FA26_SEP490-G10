package com.jeps.modules.manager.lessons.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.LessonStatusEnum;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonInput;
import com.jeps.modules.manager.lessons.dto.LessonDtos.LessonRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Đọc/ghi bảng lessons cho trang quản lý bài học.
 * Kỹ năng của bài học chỉ đọc từ cột skill_type; khi ghi thì điền cả lesson_type (bài không có kỹ năng lưu là THEORY).
 */
@Repository("managerLessonRepository")
public class LessonRepository {

    /**
     * Cột chuẩn dùng để phân loại kỹ năng bài học.
     */
    private static final String SKILL_VALUE = "skill_type";

    private static final String LESSON_SELECT = """
            SELECT lesson_id,
                   course_id,
                   title AS lesson_title,
                   COALESCE(skill_type, lesson_type) AS skill_value,
                   order_index,
                   description,
                   content,
                   section_name,
                   duration_minutes,
                   is_free_preview,
                   status
            FROM lessons
            """;

    private final JdbcTemplate jdbcTemplate;

    private final RowMapper<LessonRow> lessonRowMapper = (resultSet, rowNumber) -> new LessonRow(
            resultSet.getLong("lesson_id"),
            resultSet.getLong("course_id"),
            resultSet.getInt("order_index"),
            resultSet.getString("lesson_title"),
            resultSet.getString("description"),
            resultSet.getString("content"),
            resultSet.getString("section_name"),
            resultSet.getObject("duration_minutes", Integer.class),
            resultSet.getBoolean("is_free_preview"),
            LessonStatusEnum.fromParam(resultSet.getString("status")),
            resultSet.getString("skill_value"));

    /**
     * Khởi tạo repository với JdbcTemplate.
     */
    public LessonRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Lấy toàn bộ bài học của khóa học theo thứ tự.
     */
    public List<LessonRow> findByCourse(long courseId) {
        return jdbcTemplate.query(LESSON_SELECT + " WHERE course_id = ? ORDER BY order_index, lesson_id",
                lessonRowMapper, courseId);
    }

    /**
     * Lấy một bài học theo ID.
     */
    public Optional<LessonRow> findById(long lessonId) {
        return jdbcTemplate.query(LESSON_SELECT + " WHERE lesson_id = ?", lessonRowMapper, lessonId)
                .stream()
                .findFirst();
    }

    /**
     * Lấy ID các bài học của một kỹ năng trong khóa học theo thứ tự (skill null là cột "Khác").
     */
    public List<Long> findIdsInOrder(long courseId, String skill) {
        return jdbcTemplate.queryForList(
                "SELECT lesson_id FROM lessons WHERE course_id = ? AND " + SKILL_VALUE
                        + " IS NOT DISTINCT FROM ? ORDER BY order_index, lesson_id",
                Long.class, courseId, skill);
    }

    /**
     * Vị trí tiếp theo ở cuối khóa học: order_index là một dãy 1..N duy nhất cho mỗi khóa học.
     */
    public int nextOrderIndex(long courseId) {
        Integer highest = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(order_index), 0) FROM lessons WHERE course_id = ?",
                Integer.class, courseId);
        return highest == null ? 1 : highest + 1;
    }

    /**
     * Lấy skill_type gốc (không lấy lesson_type thay thế), dùng để nhận biết bài kiểm tra cột mốc.
     */
    public Optional<String> findRawSkillType(long lessonId) {
        return jdbcTemplate.query("SELECT " + SKILL_VALUE + " FROM lessons WHERE lesson_id = ?",
                        (rs, row) -> rs.getString(1), lessonId)
                .stream()
                .filter(java.util.Objects::nonNull)
                .findFirst();
    }

    /**
     * Giá trị lesson_type khi lưu bài học. Bài thuộc cột "Khác" không có kỹ năng nên KHÔNG được lưu là EXAM,
     * nếu không phía học viên (Lesson.isMilestoneExam()) sẽ coi đó là bài kiểm tra cột mốc.
     */
    private static String lessonTypeFor(String skillType) {
        return (skillType != null && !skillType.isBlank()) ? skillType : OTHER_LESSON_TYPE;
    }

    private static final String OTHER_LESSON_TYPE = "THEORY";

    /**
     * Thêm bài học mới với ID lấy từ sequence của bảng lessons và trả về ID đó.
     */
    public long insert(long courseId, LessonInput input, int orderIndex) {
        Long lessonId = jdbcTemplate.queryForObject(
                "SELECT nextval(pg_get_serial_sequence('lessons', 'lesson_id'))", Long.class);
        if (lessonId == null) {
            throw new IllegalStateException("Không lấy được mã bài học mới từ sequence của bảng lessons.");
        }
        String skillType = input.skill();
        String lessonType = lessonTypeFor(skillType);
        jdbcTemplate.update("""
                        INSERT INTO lessons (lesson_id, course_id,
                                             title,
                                             skill_type, lesson_type,
                                             order_index,
                                             description, content, section_name,
                                             duration_minutes, is_free_preview, status,
                                             created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                        """,
                lessonId, courseId,
                input.title(),
                skillType, lessonType,
                orderIndex,
                input.description(), input.content(), input.sectionName(),
                input.durationMinutes(), input.freePreview(), input.status());
        return lessonId;
    }

    /**
     * Thêm bài thi của khóa học (giữa kỳ/cuối kỳ) trỏ tới đề thi examId qua lessons.exam_id; trả về ID bài học.
     */
    public long insertExamLesson(long courseId, LessonInput input, int orderIndex, long examId) {
        long lessonId = insert(courseId, input, orderIndex);
        jdbcTemplate.update("UPDATE lessons SET exam_id = ? WHERE lesson_id = ?", examId, lessonId);
        return lessonId;
    }

    /**
     * Một bài thi trong khóa học: bài trỏ tới đề thi (exam_id) hoặc bài có skill_type EXAM/MILESTONE (dữ liệu cũ).
     * examType là loại đề (MIDTERM, FINAL, ...); null nếu bài chưa gắn đề.
     */
    public record ExamLessonLink(long lessonId, Long examId, String examType) {

        /** Là bài thi cuối kỳ. */
        public boolean isFinal() {
            return "FINAL".equalsIgnoreCase(examType);
        }

        /** Là bài thi giữa kỳ (kể cả bài cột mốc cũ chưa gắn đề hoặc gắn đề MILESTONE). */
        public boolean isMidterm() {
            return !isFinal();
        }
    }

    /**
     * Các bài thi của khóa học theo thứ tự, kèm đề thi được gắn (nếu có).
     */
    public List<ExamLessonLink> findExamLessons(long courseId) {
        return jdbcTemplate.query("""
                        SELECT l.lesson_id, l.exam_id, e.exam_type
                        FROM lessons l
                        LEFT JOIN exams e ON e.exam_id = l.exam_id
                        WHERE l.course_id = ?
                          AND (l.exam_id IS NOT NULL
                               OR UPPER(COALESCE(l.skill_type, l.lesson_type, '')) IN ('EXAM', 'MILESTONE'))
                        ORDER BY l.order_index, l.lesson_id
                        """,
                (rs, row) -> new ExamLessonLink(rs.getLong("lesson_id"), rs.getObject("exam_id", Long.class),
                        rs.getString("exam_type")),
                courseId);
    }

    /**
     * Cập nhật thông tin bài học.
     */
    public void update(long lessonId, LessonInput input, int orderIndex) {
        String skillType = input.skill();
        String lessonType = lessonTypeFor(skillType);
        jdbcTemplate.update("""
                        UPDATE lessons
                        SET title = ?,
                            skill_type = ?, lesson_type = ?,
                            order_index = ?,
                            description = ?, content = ?, section_name = ?,
                            duration_minutes = ?, is_free_preview = ?, status = ?,
                            updated_at = NOW()
                        WHERE lesson_id = ?
                        """,
                input.title(),
                skillType, lessonType,
                orderIndex,
                input.description(), input.content(), input.sectionName(),
                input.durationMinutes(), input.freePreview(), input.status(),
                lessonId);
    }

    /**
     * Xóa bài học cùng dữ liệu liên quan: chi tiết, flashcard, tài liệu, bài luyện tập và câu hỏi của bài luyện tập.
     */
    public void delete(long lessonId) {
        jdbcTemplate.update("DELETE FROM lesson_details WHERE lesson_id = ?", lessonId);
        jdbcTemplate.update("DELETE FROM flashcards WHERE lesson_id = ?", lessonId);
        jdbcTemplate.update("DELETE FROM study_materials WHERE lesson_id = ?", lessonId);
        // Không bọc try/catch: trên PostgreSQL câu lệnh lỗi sẽ abort cả transaction, nuốt lỗi chỉ làm
        // câu DELETE lessons phía sau hỏng với thông báo khó hiểu. Để lỗi lan ra cho transaction rollback.
        List<Long> exIds = jdbcTemplate.queryForList("SELECT exercise_id FROM exercises WHERE lesson_id = ?", Long.class, lessonId);
        if (!exIds.isEmpty()) {
            for (Long exId : exIds) {
                List<Long> qIds = jdbcTemplate.queryForList("SELECT question_id FROM exercise_questions WHERE exercise_id = ?", Long.class, exId);
                jdbcTemplate.update("DELETE FROM exercise_questions WHERE exercise_id = ?", exId);
                if (!qIds.isEmpty()) {
                    for (Long qId : qIds) {
                        jdbcTemplate.update("DELETE FROM question_options WHERE question_id = ?", qId);
                        jdbcTemplate.update("DELETE FROM questions WHERE id = ?", qId);
                    }
                }
            }
            jdbcTemplate.update("DELETE FROM exercises WHERE lesson_id = ?", lessonId);
        }
        jdbcTemplate.update("DELETE FROM lessons WHERE lesson_id = ?", lessonId);
    }

    /**
     * Cập nhật trạng thái hiển thị của bài học.
     */
    public void updateStatus(long lessonId, LessonStatusEnum status) {
        jdbcTemplate.update("UPDATE lessons SET status = ?, updated_at = NOW() WHERE lesson_id = ?",
                status.name(), lessonId);
    }

    /**
     * Cập nhật vị trí của một bài học.
     */
    public void updateOrder(long lessonId, int orderIndex) {
        jdbcTemplate.update(
                "UPDATE lessons SET order_index = ?, updated_at = NOW() WHERE lesson_id = ?",
                orderIndex, lessonId);
    }

    /**
     * Đánh lại thứ tự 1..N theo đúng thứ tự danh sách ID truyền vào.
     */
    public void batchUpdateOrders(List<Long> orderedLessonIds) {
        if (orderedLessonIds == null || orderedLessonIds.isEmpty()) return;
        String sql = "UPDATE lessons SET order_index = ?, updated_at = NOW() WHERE lesson_id = ?";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                int order = i + 1;
                ps.setInt(1, order);
                ps.setLong(2, orderedLessonIds.get(i));
            }

            @Override
            public int getBatchSize() {
                return orderedLessonIds.size();
            }
        });
    }

    /**
     * Cập nhật thứ tự theo cặp danh sách ID và vị trí tương ứng.
     */
    public void batchUpdateOrders(List<Long> lessonIds, List<Integer> orders) {
        if (lessonIds == null || lessonIds.isEmpty()) return;
        String sql = "UPDATE lessons SET order_index = ?, updated_at = NOW() WHERE lesson_id = ?";
        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                int order = orders.get(i);
                ps.setInt(1, order);
                ps.setLong(2, lessonIds.get(i));
            }

            @Override
            public int getBatchSize() {
                return lessonIds.size();
            }
        });
    }

    /**
     * Đổi tên chương cho mọi bài học thuộc chương đó trong khóa học; trả về số bài được cập nhật.
     */
    public int renameSection(long courseId, String oldName, String newName) {
        return jdbcTemplate.update("UPDATE lessons SET section_name = ?, updated_at = NOW() " +
                        "WHERE course_id = ? AND section_name = ?", newName, courseId, oldName);
    }

    /**
     * Bỏ tên chương khỏi mọi bài học thuộc chương đó; trả về số bài được cập nhật.
     */
    public int clearSection(long courseId, String sectionName) {
        return jdbcTemplate.update("UPDATE lessons SET section_name = NULL, updated_at = NOW() " +
                        "WHERE course_id = ? AND section_name = ?", courseId, sectionName);
    }

    /**
     * Trong danh sách bài học, lấy những bài đã có flashcard.
     */
    public Set<Long> findLessonIdsWithFlashcards(List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) return Set.of();
        String inSql = String.join(",", Collections.nCopies(lessonIds.size(), "?"));
        List<Long> ids = jdbcTemplate.query(
                "SELECT DISTINCT lesson_id FROM flashcards WHERE lesson_id IN (" + inSql + ")",
                (rs, rowNum) -> rs.getLong("lesson_id"),
                lessonIds.toArray());
        return new HashSet<>(ids);
    }

    /**
     * Trong danh sách bài học, lấy những bài đã có bài luyện tập.
     */
    public Set<Long> findLessonIdsWithExercises(List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) return Set.of();
        String inSql = String.join(",", Collections.nCopies(lessonIds.size(), "?"));
        List<Long> ids = jdbcTemplate.query(
                "SELECT DISTINCT lesson_id FROM exercises WHERE lesson_id IN (" + inSql + ")",
                (rs, rowNum) -> rs.getLong("lesson_id"),
                lessonIds.toArray());
        return new HashSet<>(ids);
    }

    /** Bài có flashcard và bài có bài luyện tập do manager tạo trong một khóa học. */
    public record LessonKindIds(Set<Long> flashcardLessonIds, Set<Long> practiceLessonIds) {
    }

    /**
     * Một truy vấn duy nhất theo khóa học: bài nào có flashcard, bài nào có bài luyện tập do manager tạo
     * (bỏ qua bài tập hệ thống tự sinh khi learner bấm "Làm bài trắc nghiệm":
     * tiêu đề "Bài tập trắc nghiệm: ..." / "Bài tập trắc nghiệm bài #...").
     */
    public LessonKindIds findLessonKindIds(long courseId) {
        Set<Long> flashcardIds = new HashSet<>();
        Set<Long> practiceIds = new HashSet<>();
        jdbcTemplate.query("""
                SELECT l.lesson_id,
                       EXISTS (SELECT 1 FROM flashcards f
                               WHERE f.lesson_id = l.lesson_id
                                 -- bỏ thẻ cá nhân học viên tự gắn vào bài (chỉ tính thẻ chính thức)
                                 AND NOT EXISTS (SELECT 1 FROM users u
                                                 WHERE u.user_id = f.creator_id
                                                   AND u.role NOT IN ('MANAGER', 'ADMIN'))) AS has_flashcard,
                       EXISTS (SELECT 1 FROM exercises e
                               WHERE e.lesson_id = l.lesson_id
                                 AND COALESCE(e.exercise_title, '') NOT LIKE 'Bài tập trắc nghiệm: %'
                                 AND COALESCE(e.exercise_title, '') NOT LIKE 'Bài tập trắc nghiệm bài #%') AS has_practice
                FROM lessons l
                WHERE l.course_id = ?
                """, rs -> {
            long lessonId = rs.getLong("lesson_id");
            if (rs.getBoolean("has_flashcard")) flashcardIds.add(lessonId);
            if (rs.getBoolean("has_practice")) practiceIds.add(lessonId);
        }, courseId);
        return new LessonKindIds(flashcardIds, practiceIds);
    }

    private static final Logger log = LoggerFactory.getLogger(LessonRepository.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * Lấy các bài học đã có học viên học: có kết quả hoặc lượt làm bài luyện tập, có trong tiến độ lịch trình học,
     * hoặc nằm trong phần tiến độ (progress_percent) của học viên đã đăng ký.
     */
    public Set<Long> findStudiedLessonIds(long courseId, List<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> studiedIds = new HashSet<>();
        String inSql = String.join(",", Collections.nCopies(lessonIds.size(), "?"));
        Object[] params = lessonIds.toArray();

        // Có học viên nộp bài luyện tập
        studiedIds.addAll(bestEffort("exercise_results", List.of(), () -> jdbcTemplate.query(
                "SELECT DISTINCT e.lesson_id FROM exercise_results er JOIN exercises e ON e.exercise_id = er.exercise_id WHERE e.lesson_id IN (" + inSql + ")",
                (rs, rowNum) -> rs.getLong("lesson_id"),
                params)));

        // Có lượt làm bài luyện tập
        studiedIds.addAll(bestEffort("attempts", List.of(), () -> jdbcTemplate.query(
                "SELECT DISTINCT e.lesson_id FROM attempts a JOIN exercises e ON e.exercise_id = a.exercise_id WHERE e.lesson_id IN (" + inSql + ")",
                (rs, rowNum) -> rs.getLong("lesson_id"),
                params)));

        // Có trong tiến độ lịch trình học (bảng learning_paths); CAST sang TEXT để đọc được cột jsonb thành String
        try {
            List<String> progressJsons = bestEffort("learning_paths", List.of(), () -> jdbcTemplate.queryForList(
                    "SELECT CAST(lesson_progress AS TEXT) FROM learning_paths WHERE lesson_progress IS NOT NULL",
                    String.class));
            for (String json : progressJsons) {
                if (json == null || json.isBlank()) continue;
                try {
                    JsonNode root = OBJECT_MAPPER.readTree(json);
                    JsonNode lessonsNode = root.get("lessons");
                    if (lessonsNode != null && lessonsNode.isObject()) {
                        for (Long lid : lessonIds) {
                            if (lessonsNode.has(String.valueOf(lid))) {
                                studiedIds.add(lid);
                            }
                        }
                    }
                } catch (Exception parseEx) {
                    for (Long lid : lessonIds) {
                        String needle = "\"" + lid + "\"";
                        if (json.contains(needle)) {
                            studiedIds.add(lid);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Check learning_paths: {}", e.getMessage());
        }

        // Suy ra từ progress_percent của học viên đã đăng ký, chỉ tính các bài đang hiển thị với học viên
        try {
            List<Integer> percents = bestEffort("course_registrations", List.of(), () -> jdbcTemplate.queryForList(
                    "SELECT progress_percent FROM course_registrations WHERE course_id = ? AND progress_percent > 0",
                    Integer.class, courseId));
            if (!percents.isEmpty()) {
                List<LessonRow> activeLessons = findByCourse(courseId).stream()
                        .filter(LessonRow::isVisible)
                        .toList();
                int totalActive = activeLessons.size();
                if (totalActive > 0) {
                    for (Integer percent : percents) {
                        if (percent != null && percent > 0) {
                            int completedCount = (int) Math.round((percent / 100.0) * totalActive);
                            for (int i = 0; i < Math.min(completedCount, totalActive); i++) {
                                studiedIds.add(activeLessons.get(i).id());
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Check course_registrations: {}", e.getMessage());
        }

        return studiedIds;
    }

    /**
     * Kiểm tra bài học đã có học viên học chưa (cùng tiêu chí với findStudiedLessonIds).
     */
    public boolean hasLearnersStudied(long lessonId) {
        Integer resultCount = bestEffort("exercise_results", 0, () -> jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM exercise_results er JOIN exercises e ON e.exercise_id = er.exercise_id WHERE e.lesson_id = ?",
                Integer.class, lessonId));
        if (resultCount != null && resultCount > 0) return true;

        Integer attemptCount = bestEffort("attempts", 0, () -> jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM attempts a JOIN exercises e ON e.exercise_id = a.exercise_id WHERE e.lesson_id = ?",
                Integer.class, lessonId));
        if (attemptCount != null && attemptCount > 0) return true;

        try {
            List<String> progressJsons = bestEffort("learning_paths", List.of(), () -> jdbcTemplate.queryForList(
                    "SELECT CAST(lesson_progress AS TEXT) FROM learning_paths WHERE lesson_progress IS NOT NULL",
                    String.class));
            for (String json : progressJsons) {
                if (json == null || json.isBlank()) continue;
                try {
                    JsonNode root = OBJECT_MAPPER.readTree(json);
                    JsonNode lessonsNode = root.get("lessons");
                    if (lessonsNode != null && lessonsNode.has(String.valueOf(lessonId))) {
                        return true;
                    }
                } catch (Exception e) {
                    if (json.contains("\"" + lessonId + "\"")) return true;
                }
            }
        } catch (Exception ignored) {}

        Optional<LessonRow> lessonOpt = findById(lessonId);
        if (lessonOpt.isPresent()) {
            LessonRow lesson = lessonOpt.get();
            if (lesson.isVisible()) {
                try {
                    List<Integer> percents = bestEffort("course_registrations", List.of(), () -> jdbcTemplate.queryForList(
                            "SELECT progress_percent FROM course_registrations WHERE course_id = ? AND progress_percent > 0",
                            Integer.class, lesson.courseId()));
                    if (!percents.isEmpty()) {
                        List<LessonRow> activeLessons = findByCourse(lesson.courseId()).stream()
                                .filter(LessonRow::isVisible)
                                .toList();
                        int totalActive = activeLessons.size();
                        int rank = -1;
                        for (int i = 0; i < totalActive; i++) {
                            if (activeLessons.get(i).id() == lessonId) {
                                rank = i + 1;
                                break;
                            }
                        }
                        if (rank > 0 && totalActive > 0) {
                            for (Integer percent : percents) {
                                if (percent != null && percent > 0) {
                                    int completedCount = (int) Math.round((percent / 100.0) * totalActive);
                                    if (rank <= completedCount) {
                                        return true;
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        return false;
    }

    /**
     * Chạy một truy vấn kiểm tra không bắt buộc mà không làm hỏng transaction đang chạy. Trên PostgreSQL câu lệnh lỗi
     * sẽ abort cả transaction, nên trong transaction truy vấn được chạy sau một savepoint và rollback về savepoint khi lỗi;
     * khi đó trả về giá trị fallback để tiếp tục.
     */
    private <T> T bestEffort(String label, T fallback, java.util.function.Supplier<T> query) {
        T result = jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<T>) connection -> {
            java.sql.Savepoint savepoint = connection.getAutoCommit() ? null : connection.setSavepoint();
            try {
                T value = query.get();
                if (savepoint != null) connection.releaseSavepoint(savepoint);
                return value;
            } catch (org.springframework.dao.DataAccessException exception) {
                if (savepoint != null) connection.rollback(savepoint);
                log.debug("Optional check on {} failed: {}", label, exception.getMessage());
                return fallback;
            }
        });
        return result == null ? fallback : result;
    }
}
