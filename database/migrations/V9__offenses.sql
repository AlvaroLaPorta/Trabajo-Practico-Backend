CREATE TABLE db_user.offense (
    id uuid PRIMARY KEY,
    debate_id uuid NOT NULL,
    user_sub varchar(200) NOT NULL,
    category_id bigint NOT NULL,
    role varchar(20) NOT NULL,
    kind varchar(30) NOT NULL,
    ranked boolean NOT NULL,
    counts_for_escalation boolean NOT NULL,
    stage_after integer NOT NULL,
    penalty_points integer NOT NULL,
    occurred_at timestamptz NOT NULL,
    CONSTRAINT uk_offense_debate_user_role UNIQUE (debate_id,user_sub,role)
);
CREATE INDEX idx_offense_user_mode_time ON db_user.offense (user_sub,ranked,occurred_at);
