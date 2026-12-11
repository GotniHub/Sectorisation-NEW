-- Run once using psql with an administrator account on a new dedicated project.
-- Existing roles or schemas cause a rollback rather than changing their grants.
\set ON_ERROR_STOP on
BEGIN;
CREATE ROLE sectoris_app LOGIN NOINHERIT NOCREATEDB NOCREATEROLE;
CREATE SCHEMA sectoris;
REVOKE ALL ON SCHEMA sectoris FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA sectoris TO sectoris_app;
GRANT CONNECT ON DATABASE postgres TO sectoris_app;
\password sectoris_app
COMMIT;
