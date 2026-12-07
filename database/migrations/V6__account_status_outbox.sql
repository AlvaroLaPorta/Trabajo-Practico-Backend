CREATE TABLE db_user.account_status_outbox (
    id uuid PRIMARY KEY,
    user_sub varchar(200) NOT NULL,
    status varchar(20) NOT NULL,
    occurred_at timestamptz NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    delivered_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    last_error varchar(1000),
    version bigint NOT NULL DEFAULT 0
);
CREATE INDEX idx_account_status_outbox_pending ON db_user.account_status_outbox (delivered_at, next_attempt_at);
