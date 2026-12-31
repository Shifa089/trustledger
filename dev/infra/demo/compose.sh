#!/usr/bin/env bash
# docker compose for the live demo (ADR 0024), with the secrets file and the image tag filled in. Use it for every
# compose command on the instance, e.g.
#   sudo /opt/trustledger/current/infra/demo/compose.sh ps
#   sudo /opt/trustledger/current/infra/demo/compose.sh logs -f --tail 100 core-app
#   sudo /opt/trustledger/current/infra/demo/compose.sh stats      (docker stats for this stack: memory vs. limits)
#
# The tag is TRUSTLEDGER_TAG if set (deploy.sh sets it), else the one deployed last (state/current-tag).
# A variable in the shell environment wins over the same name in --env-file, so the tag can't be overridden by .env.
set -euo pipefail

TRUSTLEDGER_HOME="${TRUSTLEDGER_HOME:-/opt/trustledger}"
dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ -z "${TRUSTLEDGER_TAG:-}" ]]; then
    TRUSTLEDGER_TAG="$(cat "$TRUSTLEDGER_HOME/state/current-tag" 2>/dev/null || true)"
fi
if [[ -z "$TRUSTLEDGER_TAG" ]]; then
    echo "compose.sh: no image tag yet (deploy once first, or set TRUSTLEDGER_TAG)" >&2
    exit 1
fi
export TRUSTLEDGER_TAG

exec docker compose -f "$dir/docker-compose.demo.yml" --env-file "$TRUSTLEDGER_HOME/.env" "$@"
