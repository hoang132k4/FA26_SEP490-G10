-- Needed by private supplementary quizzes when the application uses quizzes.
-- This project does not run Flyway; apply before deploying the new mapping.
ALTER TABLE quizzes ADD COLUMN IF NOT EXISTS owner_user_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_quizzes_owner_user_id ON quizzes(owner_user_id)
    WHERE owner_user_id IS NOT NULL;
