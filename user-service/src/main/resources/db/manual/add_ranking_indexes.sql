-- Apply to an existing db_user schema after its business tables have been created.
CREATE INDEX IF NOT EXISTS idx_score_ranking
    ON db_user.user_category_score (dq_points DESC, id ASC);
CREATE INDEX IF NOT EXISTS idx_score_category_ranking
    ON db_user.user_category_score (category_id, dq_points DESC, id ASC);
