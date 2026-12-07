-- Preserve existing registrations if the legacy schema was used previously.
CREATE TABLE IF NOT EXISTS db_debate.curated_mediator (
    user_sub varchar(200) PRIMARY KEY
);

DO $$
BEGIN
    IF to_regclass('debate_service.curated_mediator') IS NOT NULL THEN
        INSERT INTO db_debate.curated_mediator (user_sub)
        SELECT user_sub FROM debate_service.curated_mediator
        ON CONFLICT (user_sub) DO NOTHING;
    END IF;
END
$$;
