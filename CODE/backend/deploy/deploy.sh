#!/usr/bin/env bash
# Deploys one image tag on the EC2 host, waits for readiness and rolls back to the previous tag on failure.
# Usage (as root, normally through SSM from GitHub Actions): bash deploy.sh <image-tag>
# Needs $STATE_DIR/config/compose.env and $STATE_DIR/config/app.env (see README.md).
# Rollback only restores the previous image: database migrations already applied by Flyway stay applied.
set -euo pipefail

TAG="${1:?usage: deploy.sh <image-tag>}"
[[ "$TAG" =~ ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ ]] || { echo "Invalid image tag: $TAG" >&2; exit 2; }

STATE_DIR="${STATE_DIR:-/srv/foodrescue}"
DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_ENV="$STATE_DIR/config/compose.env"
APP_ENV="$STATE_DIR/config/app.env"
CURRENT_TAG_FILE="$STATE_DIR/config/current-tag"
HEALTH_URL="http://127.0.0.1:8080/actuator/health/readiness"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-300}"

for file in "$COMPOSE_ENV" "$APP_ENV" "$STATE_DIR/keys/jwt-private.pem" "$STATE_DIR/keys/jwt-public.pem"; do
  [[ -f "$file" ]] || { echo "Missing $file" >&2; exit 2; }
done

compose() {
  local tag="$1"; shift
  IMAGE_TAG="$tag" STATE_DIR="$STATE_DIR" APP_ENV_FILE="$APP_ENV" \
    docker compose --project-directory "$DEPLOY_DIR" -f "$DEPLOY_DIR/docker-compose.prod.yml" \
    --env-file "$COMPOSE_ENV" "$@"
}

wait_ready() {
  local deadline=$((SECONDS + HEALTH_TIMEOUT))
  until curl -fsS --max-time 5 "$HEALTH_URL" >/dev/null 2>&1; do
    if (( SECONDS >= deadline )); then return 1; fi
    sleep 5
  done
}

previous="$(cat "$CURRENT_TAG_FILE" 2>/dev/null || true)"
echo "Deploying $TAG (previous: ${previous:-none})"

compose "$TAG" pull app
compose "$TAG" up -d --remove-orphans

if wait_ready; then
  echo "$TAG" > "$CURRENT_TAG_FILE"
  docker image prune -af --filter "until=168h" >/dev/null || true
  echo "Deployed $TAG: readiness UP"
  exit 0
fi

echo "Readiness did not report UP within ${HEALTH_TIMEOUT}s for $TAG. Recent app logs:" >&2
compose "$TAG" logs --no-color --tail 100 app >&2 || true
if [[ -n "$previous" && "$previous" != "$TAG" ]]; then
  echo "Rolling back to $previous" >&2
  compose "$previous" up -d --remove-orphans
  if wait_ready; then echo "Rolled back to $previous" >&2; else echo "Rollback to $previous is not ready either" >&2; fi
fi
exit 1
