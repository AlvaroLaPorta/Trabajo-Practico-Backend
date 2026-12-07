-- Runs once, connected to POSTGRES_DB ("debates") as the superuser
CREATE SCHEMA IF NOT EXISTS db_user;
CREATE SCHEMA IF NOT EXISTS db_debate;
CREATE SCHEMA IF NOT EXISTS db_voting;
-- only if debate-service keeps the EXCLUDE overlap constraint on user_commitment
CREATE EXTENSION IF NOT EXISTS btree_gist;
-- Keycloak keeps its own database
CREATE DATABASE keycloak;