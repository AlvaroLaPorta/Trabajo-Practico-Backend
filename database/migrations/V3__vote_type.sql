-- Add vote type while preserving existing ballot rows as debater votes.
ALTER TABLE db_voting.vote ADD COLUMN vote_type varchar(20);
UPDATE db_voting.vote SET vote_type = 'DEBATTER' WHERE vote_type IS NULL;
ALTER TABLE db_voting.vote ALTER COLUMN vote_type SET NOT NULL;
ALTER TABLE db_voting.vote DROP CONSTRAINT IF EXISTS uk_vote_session_voter;
ALTER TABLE db_voting.vote ADD CONSTRAINT uk_vote_session_voter_type
    UNIQUE (session_id, voter_sub, vote_type);
