-- Apply once to databases created before virtual debates were supported.
ALTER TABLE db_debate.debate ADD COLUMN debate_format varchar(20) NOT NULL DEFAULT 'PRESENCIAL';
ALTER TABLE db_debate.debate ADD COLUMN meeting_url varchar(2048);
ALTER TABLE db_debate.debate ALTER COLUMN place_id DROP NOT NULL;
ALTER TABLE db_debate.debate ADD CONSTRAINT ck_debate_format CHECK (
    (debate_format = 'PRESENCIAL' AND place_id IS NOT NULL AND meeting_url IS NULL)
    OR (debate_format = 'VIRTUAL' AND place_id IS NULL AND meeting_url IS NOT NULL AND NOT ranked)
);
