CREATE TABLE db_user.offense_score_evidence (
    user_sub varchar(200) NOT NULL,
    category_id bigint NOT NULL,
    occurred_at timestamptz NOT NULL,
    dq_points integer NOT NULL CHECK (dq_points >= 0),
    ranked_debates_completed integer CHECK (ranked_debates_completed >= 0),
    source text NOT NULL CHECK (btrim(source) <> ''),
    PRIMARY KEY (user_sub, category_id, occurred_at)
);

CREATE INDEX idx_outbox_undelivered_offense_user
    ON db_debate.outbox_event ((payload->>'userSub'))
    WHERE event_type = 'OFFENSE' AND status <> 'DELIVERED';
CREATE INDEX idx_outbox_undelivered_result_order
    ON db_debate.outbox_event (created_at, id)
    WHERE event_type = 'DEBATE_RESULT' AND status <> 'DELIVERED';
CREATE INDEX idx_outbox_undelivered_withdrawal_debate
    ON db_debate.outbox_event (aggregate_id)
    WHERE event_type = 'VOTING_WITHDRAW_DEBATER' AND status <> 'DELIVERED';
