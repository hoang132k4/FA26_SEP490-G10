-- Apply once to PostgreSQL after chat-schema.sql. No separate content-copy table is needed.
-- pg_trgm supports substring search for Vietnamese and Japanese strings of at least 3 characters.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_chat_registration_access
    ON course_registrations(user_id, status, course_id);
CREATE INDEX IF NOT EXISTS idx_chat_lessons_course_status
    ON lessons(course_id, status);
CREATE INDEX IF NOT EXISTS idx_chat_materials_lesson_status
    ON study_materials(lesson_id, status);

CREATE INDEX IF NOT EXISTS idx_chat_lesson_title_trgm ON lessons USING gin (title gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_lesson_description_trgm ON lessons USING gin (description gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_lesson_content_trgm ON lessons USING gin (content gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_detail_body_trgm ON lesson_details USING gin (body gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_detail_payload_trgm ON lesson_details USING gin ((CAST(payload AS TEXT)) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_material_title_trgm ON study_materials USING gin (material_title gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_material_description_trgm ON study_materials USING gin (description gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_chat_material_body_trgm ON study_materials USING gin (body_content gin_trgm_ops);
