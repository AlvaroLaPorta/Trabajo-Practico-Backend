ALTER TABLE db_debate.debate_participant ADD COLUMN result_eligible boolean NOT NULL DEFAULT false;
UPDATE db_debate.debate_participant SET result_eligible=true WHERE queue_status='ACCEPTED';
ALTER TABLE db_voting.debate_snapshot_participant ADD COLUMN active boolean NOT NULL DEFAULT true;
ALTER TABLE db_voting.debate_snapshot ADD COLUMN cancelled boolean NOT NULL DEFAULT false;
