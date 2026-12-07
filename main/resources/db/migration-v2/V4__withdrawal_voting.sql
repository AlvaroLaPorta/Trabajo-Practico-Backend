ALTER TABLE db_debate.debate_participant ADD COLUMN result_eligible boolean NOT NULL DEFAULT false;
UPDATE db_debate.debate_participant SET result_eligible=true WHERE queue_status='ACCEPTED';
