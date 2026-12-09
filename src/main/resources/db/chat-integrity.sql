-- Upgrade existing chat tables created by Hibernate ddl-auto:update.
-- Idempotent; no chat rows are changed.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'learner_chats'::regclass AND conname = 'fk_learner_chat_user') THEN
        ALTER TABLE learner_chats ADD CONSTRAINT fk_learner_chat_user
            FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'learner_chats'::regclass AND conname = 'uq_learner_chat_owner') THEN
        ALTER TABLE learner_chats ADD CONSTRAINT uq_learner_chat_owner UNIQUE (id, user_id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'learner_chat_messages'::regclass AND conname = 'fk_chat_message_owner') THEN
        ALTER TABLE learner_chat_messages ADD CONSTRAINT fk_chat_message_owner
            FOREIGN KEY (chat_id, user_id) REFERENCES learner_chats(id, user_id) ON DELETE CASCADE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'learner_chat_quotas'::regclass AND conname = 'fk_learner_chat_quota_user') THEN
        ALTER TABLE learner_chat_quotas ADD CONSTRAINT fk_learner_chat_quota_user
            FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE;
    END IF;
END $$;
