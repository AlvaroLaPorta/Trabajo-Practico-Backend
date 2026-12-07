-- Ejecutar una sola vez sobre una base existente creada antes de integrar Google Places.
-- Los lugares ya existentes conservan sus datos locales.
ALTER TABLE db_debate.place
    ALTER COLUMN name DROP NOT NULL,
    ALTER COLUMN address DROP NOT NULL,
    ALTER COLUMN latitude DROP NOT NULL,
    ALTER COLUMN longitude DROP NOT NULL;
