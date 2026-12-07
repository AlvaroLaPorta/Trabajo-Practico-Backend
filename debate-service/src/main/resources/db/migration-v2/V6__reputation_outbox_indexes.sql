CREATE INDEX idx_outbox_undelivered_offense_user
    ON db_debate.outbox_event ((payload->>'userSub'))
    WHERE event_type = 'OFFENSE' AND status <> 'DELIVERED';
CREATE INDEX idx_outbox_undelivered_result_order
    ON db_debate.outbox_event (created_at, id)
    WHERE event_type = 'DEBATE_RESULT' AND status <> 'DELIVERED';
CREATE INDEX idx_outbox_undelivered_withdrawal_debate
    ON db_debate.outbox_event (aggregate_id)
    WHERE event_type = 'VOTING_WITHDRAW_DEBATER' AND status <> 'DELIVERED';
