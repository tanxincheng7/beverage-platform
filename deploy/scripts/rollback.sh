#!/usr/bin/env bash
# 通过指定镜像 Tag 秒级回滚 backend（可选联动 admin-web）并轮询 /actuator/health。
# 防双挂保护：回滚前查询数据库 flyway_schema_history 最新已迁移版本并与目标镜像声明版本比较；
# 数据库迁移不可回滚，必须显式传入 --confirm-schema-compatible 且目标版本不得低于当前数据库版本。
# 用法：bash deploy/scripts/rollback.sh <backend-image-tag> [admin-web-image-tag] --confirm-schema-compatible [--target-migration=12]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${ENV_FILE:-$SCRIPT_DIR/../.env.prod}"
COMPOSE_FILE="$SCRIPT_DIR/../docker-compose.prod.yml"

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

CONFIRM_SCHEMA_COMPATIBLE=false
TARGET_MIGRATION_VERSION="${TARGET_MIGRATION_VERSION:-}"
POSITIONAL=()
for arg in "$@"; do
  case "$arg" in
    --confirm-schema-compatible)
      CONFIRM_SCHEMA_COMPATIBLE=true
      ;;
    --target-migration=*)
      TARGET_MIGRATION_VERSION="${arg#*=}"
      ;;
    --target-migration)
      echo "--target-migration 请使用 --target-migration=<version> 形式传入" >&2
      exit 2
      ;;
    *)
      POSITIONAL+=("$arg")
      ;;
  esac
done

if [[ ${#POSITIONAL[@]} -lt 1 || -z "${POSITIONAL[0]:-}" ]]; then
  echo "Usage: $0 <backend-image-tag> [admin-web-image-tag] --confirm-schema-compatible [--target-migration=<version>]" >&2
  exit 2
fi
if [[ ! -f "$ENV_FILE" ]]; then
  echo "env file not found: $ENV_FILE" >&2
  exit 1
fi

TARGET_BACKEND_TAG="${POSITIONAL[0]}"
TARGET_ADMIN_TAG="${POSITIONAL[1]:-}"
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

# 读取目标镜像声明的最高迁移版本（Dockerfile LABEL org.beverage.flyway-max-version）
if [[ -z "$TARGET_MIGRATION_VERSION" ]]; then
  image_migration="$(docker image inspect --format '{{ index .Config.Labels "org.beverage.flyway-max-version" }}' \
    "${BACKEND_IMAGE_NAME}:${TARGET_BACKEND_TAG}" 2>/dev/null || true)"
  if [[ "$image_migration" != "<no value>" && "$image_migration" != "null" ]]; then
    TARGET_MIGRATION_VERSION="$image_migration"
  fi
fi
TARGET_MIGRATION_VERSION="${TARGET_MIGRATION_VERSION//[$'\r\n']/}"

# 查询当前数据库已应用的最高 Flyway 迁移版本（按安装顺序最新一条成功记录）
MYSQL_CONTAINER="${MYSQL_CONTAINER:-beverage-mysql-prod}"
MYSQL_DATABASE="${MYSQL_DATABASE:-$(read_env_value MYSQL_DATABASE "$ENV_FILE")}"
MYSQL_DATABASE="${MYSQL_DATABASE:-beverage_prod}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-$(read_env_value MYSQL_BACKUP_USER "$ENV_FILE")}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-root}"
MYSQL_ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:-$(read_env_value MYSQL_ROOT_PASSWORD "$ENV_FILE")}"
MYSQL_BACKUP_PASSWORD="${MYSQL_BACKUP_PASSWORD:-$MYSQL_ROOT_PASSWORD}"
if [[ -z "$MYSQL_BACKUP_PASSWORD" ]]; then
  echo "无法查询数据库迁移版本：请在 deploy/.env.prod 配置 MYSQL_ROOT_PASSWORD 或 MYSQL_BACKUP_PASSWORD" >&2
  exit 1
fi

CURRENT_DB_VERSION="$(docker exec -e MYSQL_PWD="$MYSQL_BACKUP_PASSWORD" "$MYSQL_CONTAINER" \
  mysql -N -B -u"$MYSQL_BACKUP_USER" "$MYSQL_DATABASE" \
  -e "SELECT version FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1" \
  2>/dev/null | tr -d '\r' | tail -n 1 || true)"
if [[ -z "$CURRENT_DB_VERSION" ]]; then
  echo "无法读取数据库 ${MYSQL_DATABASE} 的 flyway_schema_history 最高迁移版本；中止回滚（请确认 MySQL 容器/口令/迁移记录）" >&2
  exit 1
fi

echo "当前数据库最高已迁移版本: ${CURRENT_DB_VERSION}"
echo "目标后端镜像声明最高迁移版本: ${TARGET_MIGRATION_VERSION:-<未声明>}"

version_lt() {
  # 返回 0 表示 $1 < $2（按版本号排序）
  local a="$1" b="$2"
  [[ "$a" != "$b" ]] || return 1
  [[ "$(printf '%s\n%s\n' "$a" "$b" | sort -V | head -n 1)" == "$a" ]]
}

if [[ -n "$TARGET_MIGRATION_VERSION" ]] && version_lt "$TARGET_MIGRATION_VERSION" "$CURRENT_DB_VERSION"; then
  echo "中止回滚：目标镜像最高迁移版本(${TARGET_MIGRATION_VERSION})低于当前数据库已迁移版本(${CURRENT_DB_VERSION})。" >&2
  echo "数据库迁移不可回滚，须先确认向后兼容或执行补偿迁移。" >&2
  exit 1
fi

if [[ "$CONFIRM_SCHEMA_COMPATIBLE" != "true" ]]; then
  echo "中止回滚：未显式确认 schema 兼容性。当前数据库最高已迁移版本=${CURRENT_DB_VERSION}。" >&2
  echo "数据库迁移不可回滚，须先确认向后兼容或执行补偿迁移；确认后请追加参数 --confirm-schema-compatible 重新执行。" >&2
  exit 1
fi

export BACKEND_TAG="$TARGET_BACKEND_TAG"
if [[ -n "$TARGET_ADMIN_TAG" ]]; then
  export ADMIN_WEB_TAG="$TARGET_ADMIN_TAG"
fi

echo "schema 兼容性已确认；rolling back to backend tag=${TARGET_BACKEND_TAG} admin-web tag=${TARGET_ADMIN_TAG:-<unchanged>}"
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
