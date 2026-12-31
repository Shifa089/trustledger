#!/usr/bin/env bash
# Nightly reset of the live demo (Day 33 F5, ADR 0024): everything visitors did during the day is thrown away and
# the demo data is restored from the seed. Runs on the instance as root, from cron (infra/demo/README.md):
#
#   30 21 * * * root /opt/trustledger/current/scripts/reset-demo.sh --yes >> /var/log/trustledger-reset.log 2>&1
#   (21:30 UTC = 03:00 India time, after the 02:00 reconciliation run)
#
# By hand:  sudo /opt/trustledger/current/scripts/reset-demo.sh --yes
#
# Steps:
#   1. Stop both apps and Keycloak (nothing writes while the data goes).
#   2. Drop and recreate the TrustLedger and Keycloak databases. DROP DATABASE also removes the append-only ledger
#      and audit tables, whose triggers only refuse UPDATE and DELETE on rows.
#   3. Empty Redis (rate limits, idempotency fast path, caches) and recreate Kafka with an empty volume, so no event
#      or consumer offset from before survives; restart Mailpit (it keeps mail in memory).
#   4. Start everything and wait until it is healthy. On startup Flyway recreates the schemas, the Spring profile
#      "demo" seeds customer1 and customer2 (FULL KYC, ₹50,000 and ₹10,000) and Keycloak imports the demo realm
#      again (users, passwords, clients exactly as in infra/demo/keycloak/realm-demo.json).
#
# Never touched: the Caddy volumes (the TLS certificate; a new one every night would hit Let's Encrypt's rate limits)
# and /opt/trustledger/.env. Objects in the S3 buckets are not deleted here: their lifecycle rule expires every
# object after one day (README step 2), and nothing in the fresh database points at them anymore.
#
# Downtime: about 2-4 minutes. Exit code 0 only if every container is healthy again.
set -euo pipefail

TRUSTLEDGER_HOME="${TRUSTLEDGER_HOME:-/opt/trustledger}"
STATE="$TRUSTLEDGER_HOME/state"
COMPOSE="$TRUSTLEDGER_HOME/current/infra/demo/compose.sh"
KAFKA_VOLUME=trustledger-demo-kafka

log() { printf '%s reset-demo: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"; }
die() { log "FAIL: $*" >&2; exit 1; }

if [[ "${1:-}" != "--yes" ]]; then
    echo "usage: reset-demo.sh --yes   (deletes ALL live demo data and restores the demo seed)" >&2
    exit 2
fi
[[ $EUID -eq 0 ]] || die "run as root (cron does; by hand use sudo)"
[[ -x "$COMPOSE" ]] || die "$COMPOSE not found: deploy once before resetting"

compose() { "$COMPOSE" "$@"; }

# Never at the same time as a deploy.
mkdir -p "$STATE"
exec 9>"$STATE/lock"
flock -w 900 9 || die "a deploy is still running"

log "start (release $(cat "$STATE/current-tag" 2>/dev/null || echo unknown))"

log "1/4 stopping core-app, risk-aml-service and keycloak"
compose stop core-app risk-aml-service keycloak

log "2/4 recreating the trustledger and keycloak databases"
compose up -d --wait postgres
# The names come from the container's own environment (POSTGRES_DB, POSTGRES_USER), never from this script, so
# the single quotes are deliberate: the variables expand inside the container.
# shellcheck disable=SC2016
compose exec -T postgres sh -ec '
    psql -v ON_ERROR_STOP=1 -q -U "$POSTGRES_USER" -d postgres \
        -c "DROP DATABASE IF EXISTS \"$POSTGRES_DB\" WITH (FORCE)" \
        -c "CREATE DATABASE \"$POSTGRES_DB\" OWNER \"$POSTGRES_USER\"" \
        -c "DROP DATABASE IF EXISTS keycloak WITH (FORCE)" \
        -c "CREATE DATABASE keycloak OWNER keycloak"'

log "3/4 emptying Redis, recreating Kafka, restarting Mailpit"
compose up -d --wait redis
# shellcheck disable=SC2016  # REDIS_PASSWORD expands inside the container
compose exec -T redis sh -ec 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli FLUSHALL' >/dev/null
compose rm -s -f kafka
docker volume rm "$KAFKA_VOLUME" >/dev/null
compose restart mailpit

log "4/4 starting everything (Flyway, demo seed, realm import)"
if ! compose up -d --wait --wait-timeout 600; then
    compose ps -a || true
    die "the stack did not become healthy after the reset; check: compose.sh logs --tail 200 core-app keycloak"
fi

log "done: demo data restored"
