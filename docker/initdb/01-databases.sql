-- Used by docker-compose.yml (the local "db" container). The single-image deployment creates these itself.
CREATE DATABASE nopilot_users;
CREATE DATABASE nopilot_repositories;
CREATE DATABASE nopilot_ai;
\connect nopilot_ai
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
