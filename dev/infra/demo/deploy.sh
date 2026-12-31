#!/usr/bin/env bash
# Deploys one release of the live demo on the instance (ADR 0024). Normally started by the SSM document
# TrustLedger-Deploy (infra/demo/aws/ssm-deploy-document.yaml), which CI sends after pushing the images and which
# first downloads this commit's infra/demo and scripts into /opt/trustledger/releases/<sha>. By hand (root):
#
#   sudo /opt/trustledger/current/infra/demo/deploy.sh --rollback      back to the release before the current one
#   sudo /opt/trustledger/releases/<sha>/infra/demo/deploy.sh <sha>    any release whose files are still there
#
# Steps: pull the images tagged <sha>, "docker compose up -d --wait" (every container healthy within 10 minutes),
# then point /opt/trustledger/current at the release and record the tags. If the new release doesn't get healthy,
# the release that was running before is started again and the script fails, so CI's deploy job goes red.
#
# Layout under /opt/trustledger (TRUSTLEDGER_HOME):
#   .env                    secrets and settings (README; never in Git)
#   releases/<sha>/         infra/demo and scripts of that commit
#   current -> releases/<sha>
#   state/current-tag, state/previous-tag, state/lock (shared with scripts/reset-demo.sh)
set -euo pipefail

TRUSTLEDGER_HOME="${TRUSTLEDGER_HOME:-/opt/trustledger}"
STATE="$TRUSTLEDGER_HOME/state"
KEEP_RELEASES=5

log() { printf '%s deploy: %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"; }
die() { log "FAIL: $*" >&2; exit 1; }

[[ $EUID -eq 0 ]] || die "run as root (SSM Run Command does; by hand use sudo)"
[[ -f "$TRUSTLEDGER_HOME/.env" ]] || die "$TRUSTLEDGER_HOME/.env is missing (infra/demo/README.md, step 6)"
mkdir -p "$STATE"

# One deploy or reset at a time.
exec 9>"$STATE/lock"
flock -w 900 9 || die "another deploy or reset is still running"

current="$(cat "$STATE/current-tag" 2>/dev/null || true)"
previous="$(cat "$STATE/previous-tag" 2>/dev/null || true)"

case "${1:-}" in
    --rollback)
        [[ -n "$previous" ]] || die "no previous release recorded"
        target="$previous"
        ;;
    *)
        [[ "${1:-}" =~ ^[0-9a-f]{40}$ ]] || die "usage: deploy.sh <40-character commit SHA> | --rollback"
        target="$1"
        ;;
esac

release="$TRUSTLEDGER_HOME/releases/$target"
[[ -f "$release/infra/demo/docker-compose.demo.yml" ]] \
    || die "no files for $target in $release; deploy it through the SSM document, which downloads them"

up() { # <tag>: start that release and wait until every container is healthy
    TRUSTLEDGER_TAG="$1" "$TRUSTLEDGER_HOME/releases/$1/infra/demo/compose.sh" up -d --remove-orphans --wait --wait-timeout 600
}

log "deploying $target (running now: ${current:-nothing})"
TRUSTLEDGER_TAG="$target" "$release/infra/demo/compose.sh" pull --quiet

if ! up "$target"; then
    log "release $target did not become healthy:"
    TRUSTLEDGER_TAG="$target" "$release/infra/demo/compose.sh" ps -a || true
    if [[ -n "$current" && "$current" != "$target" && -d "$TRUSTLEDGER_HOME/releases/$current" ]]; then
        log "starting $current again"
        up "$current" || log "$current did not become healthy either; check the logs (compose.sh logs)"
    fi
    die "deploy of $target failed"
fi

ln -sfn "$release" "$TRUSTLEDGER_HOME/current"
if [[ "$target" != "$current" ]]; then
    [[ -z "$current" ]] || echo "$current" >"$STATE/previous-tag"
    echo "$target" >"$STATE/current-tag"
fi
log "release $target is live (rollback target: $(cat "$STATE/previous-tag" 2>/dev/null || echo none))"

# Housekeeping: keep the newest release folders plus the current and previous ones; remove images that no
# container has used for a week (an older tag is pulled again from GHCR if a rollback needs it).
keep_previous="$(cat "$STATE/previous-tag" 2>/dev/null || true)"
find "$TRUSTLEDGER_HOME/releases" -mindepth 1 -maxdepth 1 -type d -printf '%T@ %f\n' | sort -rn | tail -n +$((KEEP_RELEASES + 1)) \
    | while read -r _ name; do
        [[ "$name" == "$target" || "$name" == "$keep_previous" ]] || rm -rf "${TRUSTLEDGER_HOME:?}/releases/$name"
    done
docker image prune -af --filter "until=168h" >/dev/null || true
