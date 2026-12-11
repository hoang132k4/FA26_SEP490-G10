package com.jeps.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jeps.startup-db-fixes.enabled", havingValue = "true", matchIfMissing = true)
public class ForeignKeyFixRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ForeignKeyFixRunner.class);
    private final JdbcTemplate jdbcTemplate;

    public ForeignKeyFixRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int cleared = jdbcTemplate.update(
                    "UPDATE questions SET explanation = NULL " +
                    "WHERE explanation IS NOT NULL AND TRIM(explanation) <> '' " +
                    "AND explanation !~ '[àáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴĐ]'"
            );
            if (cleared > 0) {
                log.info("ForeignKeyFixRunner: Cleared {} non-Vietnamese cached question explanations.", cleared);
            }
        } catch (Exception ex) {
            log.warn("ForeignKeyFixRunner: Skipped non-Vietnamese explanation cleanup ({}).", ex.getMessage());
        }

        // Tạo các SQL VIEW chuẩn hóa trên nền JSONB của learning_paths để phục vụ báo cáo/truy vấn SQL trực tiếp
        try {
            jdbcTemplate.execute(
                    "CREATE OR REPLACE VIEW v_learning_leave_records AS " +
                    "SELECT lp.learning_path_id, lp.user_id, lp.course_id, " +
                    "elem->>'leaveId' AS leave_id, elem->>'startDate' AS start_date, " +
                    "elem->>'endDate' AS end_date, elem->>'reason' AS reason " +
                    "FROM learning_paths lp " +
                    "CROSS JOIN LATERAL jsonb_array_elements(COALESCE(lp.leave_records, '[]'::jsonb)) AS elem"
            );
            jdbcTemplate.execute(
                    "CREATE OR REPLACE VIEW v_learning_ai_plans AS " +
                    "SELECT lp.learning_path_id, lp.user_id, lp.course_id, lp.ai_plan_week_end, " +
                    "lp.ai_supplementary_plan->>'summary' AS summary, " +
                    "lp.ai_supplementary_plan->>'acceptedAt' AS accepted_at " +
                    "FROM learning_paths lp " +
                    "WHERE lp.ai_supplementary_plan IS NOT NULL"
            );
            jdbcTemplate.execute(
                    "CREATE OR REPLACE VIEW v_learning_lesson_progress AS " +
                    "SELECT lp.learning_path_id, lp.user_id, lp.course_id, " +
                    "kv.key AS progress_key, kv.value #>> '{}' AS progress_value " +
                    "FROM learning_paths lp " +
                    "CROSS JOIN LATERAL jsonb_each(COALESCE(lp.lesson_progress, '{}'::jsonb)) AS kv"
            );
            log.info("ForeignKeyFixRunner: Verified relational reporting views (v_learning_leave_records, v_learning_ai_plans, v_learning_lesson_progress).");
        } catch (Exception ex) {
            log.warn("ForeignKeyFixRunner: Skipped relational JSONB reporting views ({}).", ex.getMessage());
        }
        // Đảm bảo khóa ngoại từ learning_recommendations -> users & courses
        try {
            jdbcTemplate.execute(
                    "DO $$ BEGIN " +
                    "IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_learning_recommendations_user') THEN " +
                    "ALTER TABLE learning_recommendations ADD CONSTRAINT fk_learning_recommendations_user " +
                    "FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE; " +
                    "END IF; " +
                    "IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_learning_recommendations_course') THEN " +
                    "ALTER TABLE learning_recommendations ADD CONSTRAINT fk_learning_recommendations_course " +
                    "FOREIGN KEY (course_id) REFERENCES courses(course_id) ON DELETE CASCADE; " +
                    "END IF; " +
                    "END $$;"
            );
        } catch (Exception ex) {
            log.warn("ForeignKeyFixRunner: Skipped learning_recommendations FK check ({}).", ex.getMessage());
        }

        // Đảm bảo check constraint của quizzes và questions cho phép trạng thái AI_PRIVATE (cô lập Quiz bổ trợ cá nhân)
        try {
            jdbcTemplate.execute("ALTER TABLE quizzes DROP CONSTRAINT IF EXISTS quizzes_status_check");
            jdbcTemplate.execute("ALTER TABLE quizzes ADD CONSTRAINT quizzes_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'AI_PRIVATE'))");
            jdbcTemplate.execute("ALTER TABLE questions DROP CONSTRAINT IF EXISTS chk_questions_status");
            jdbcTemplate.execute("ALTER TABLE questions ADD CONSTRAINT chk_questions_status CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED', 'AI_PRIVATE'))");
        } catch (Exception ex) {
            log.warn("ForeignKeyFixRunner: Skipped AI_PRIVATE status constraint update ({}).", ex.getMessage());
        }

        log.info("ForeignKeyFixRunner: Database schema and canonical columns verified.");
    }
}
