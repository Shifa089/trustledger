#!/usr/bin/env bash
# Runs once, when the postgres container starts on an empty data volume (docker-entrypoint-initdb.d): creates the
# login role and database Keycloak uses (KC_DB_* in docker-compose.demo.yml). The TrustLedger database itself is
# POSTGRES_DB, created by the image. scripts/reset-demo.sh drops and recreates both databases, but keeps the roles.
set -euo pipefail

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
    --set=kc_password="$KEYCLOAK_DB_PASSWORD" <<'SQL'
CREATE ROLE keycloak LOGIN PASSWORD :'kc_password';
CREATE DATABASE keycloak OWNER keycloak;
SQL
