#!/usr/bin/env bash
# 通过指定镜像 Tag 秒级回滚 backend（可选联动 admin-web）并轮询 /actuator/health。
# 用法：bash deploy/scripts/rollback.sh <backend-image-tag> [admin-web-image-tag]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${ENV_FILE:-$SCRIPT_DIR/../.env.prod}"
COMPOSE_FILE="$SCRIPT_DIR/../docker-compose.prod.yml"

if [[ $# -lt 1 || -z "${1:-}" ]]; then
  echo "Usage: $0 <backend-image-tag> [admin-web-image-tag]" >&2
  exit 2
fi
if [[ ! -f "$ENV_FILE" ]]; then
  echo "env file not found: $ENV_FILE" >&2
  exit 1
fi

read_env_value() {
  local key="$1" file="$2" line=""
  [[ -f "$file" ]] || return 0
  line="$(grep -E "^${key}=" "$file" | tail -n 1 || true)"
  [[ -n "$line" ]] || return 0
  local value="${line#*=}"
  value="${value%$'\r'}"
  value="${value#\"}"
  value="${value%\"}"
  value="${value#\'}"
  value="${value%\'}"
  printf '%s' "$value"
}

TARGET_BACKEND_TAG="$1"
TARGET_ADMIN_TAG="${2:-}"
BACKEND_IMAGE_NAME="${BACKEND_IMAGE:-$(read_env_value BACKEND_IMAGE "$ENV_FILE")}"
BACKEND_IMAGE_NAME="${BACKEND_IMAGE_NAME:-beverage-platform/backend}"
ADMIN_IMAGE_NAME="${ADMIN_WEB_IMAGE:-$(read_env_value ADMIN_WEB_IMAGE "$ENV_FILE")}"
ADMIN_IMAGE_NAME="${ADMIN_IMAGE_NAME:-beverage-platform/admin-web}"

if ! docker image inspect "${BACKEND_IMAGE_NAME}:${TARGET_BACKEND_TAG}" >/dev/null 2>&1; then
  echo "backend image not found locally: ${BACKEND_IMAGE_NAME}:${TARGET_BACKEND_TAG}" >&2
  exit 1
fi
if [[ -n "$TARGET_ADMIN_TAG" ]] && ! docker image inspect "${ADMIN_IMAGE_NAME}:${TARGET_ADMIN_TAG}" >/dev/null 2>&1; then
  echo "admin-web image not found locally: ${ADMIN_IMAGE_NAME}:${TARGET_ADMIN_TAG}" >&2
  exit 1
fi

export BACKEND_TAG="$TARGET_BACKEND_TAG"
if [[ -n "$TARGET_ADMIN_TAG" ]]; then
  export ADMIN_WEB_TAG="$TARGET_ADMIN_TAG"
fi

echo "rolling back to backend tag=${TARGET_BACKEND_TAG} admin-web tag=${TARGET_ADMIN_TAG:-<unchanged>}"
docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" up -d --no-build --force-recreate backend admin-web

for attempt in $(seq 1 30); do
  health="$(docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" exec -T backend \
    curl -fsS http://127.0.0.1:8080/actuator/health 2>/dev/null || true)"
  if [[ "$health" == *'"status":"UP"'* ]]; then
    echo "rollback healthy (attempt ${attempt}): backend tag=${TARGET_BACKEND_TAG}"
    exit 0
  fi
  sleep 2
done

echo "rollback health check failed: /actuator/health not UP after 60s" >&2
exit 1
