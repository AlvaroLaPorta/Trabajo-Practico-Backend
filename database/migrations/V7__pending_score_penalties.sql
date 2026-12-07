ALTER TABLE db_user.user_category_score
    ADD COLUMN pending_dq_penalty integer NOT NULL DEFAULT 0 CHECK (pending_dq_penalty >= 0),
    ADD COLUMN pending_mq_penalty integer NOT NULL DEFAULT 0 CHECK (pending_mq_penalty >= 0);
