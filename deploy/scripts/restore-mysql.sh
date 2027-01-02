#!/usr/bin/env bash
# MySQL 恢复脚本：必须显式传入 --confirm-restore 防止误覆盖生产库。
# 用法：bash deploy/scripts/restore-mysql.sh --confirm-restore <backup.sql.gz>
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${ENV_FILE:-$SCRIPT_DIR/../.env.prod}"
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

if [[ "${1:-}" != "--confirm-restore" || -z "${2:-}" ]]; then
  echo "Usage: $0 --confirm-restore <backup.sql.gz>" >&2
  echo "警告：恢复会覆盖目标数据库现有数据，必须显式传入 --confirm-restore 参数。" >&2
  exit 2
fi
BACKUP_FILE="$2"
if [[ ! -f "$BACKUP_FILE" ]]; then
  echo "backup file not found: $BACKUP_FILE" >&2
  exit 1
fi

MYSQL_CONTAINER="${MYSQL_CONTAINER:-beverage-mysql-prod}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-$(read_env_value MYSQL_BACKUP_USER "$ENV_FILE")}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-root}"
MYSQL_ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:-$(read_env_value MYSQL_ROOT_PASSWORD "$ENV_FILE")}"
MYSQL_BACKUP_PASSWORD="${MYSQL_BACKUP_PASSWORD:-$MYSQL_ROOT_PASSWORD}"
: "${MYSQL_BACKUP_PASSWORD:?请设置 MYSQL_ROOT_PASSWORD 或 MYSQL_BACKUP_PASSWORD（deploy/.env.prod）}"

echo "WARNING: restoring ${BACKUP_FILE} into container ${MYSQL_CONTAINER} (database from dump will be overwritten)"
gzip -dc "$BACKUP_FILE" | docker exec -i -e MYSQL_PWD="$MYSQL_BACKUP_PASSWORD" "$MYSQL_CONTAINER" \
  mysql -u"$MYSQL_BACKUP_USER" --default-character-set=utf8mb4
echo "restore completed: ${BACKUP_FILE}"
