#!/usr/bin/env bash
# MySQL 逻辑备份：--single-transaction --routines --triggers + gzip 压缩 + 保留 30 天。
# 依赖：宿主机可执行 docker，容器名/数据库/账号由 deploy/.env.prod 或环境变量提供。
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

MYSQL_CONTAINER="${MYSQL_CONTAINER:-beverage-mysql-prod}"
MYSQL_DATABASE="${MYSQL_DATABASE:-$(read_env_value MYSQL_DATABASE "$ENV_FILE")}"
MYSQL_DATABASE="${MYSQL_DATABASE:-beverage_prod}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-$(read_env_value MYSQL_BACKUP_USER "$ENV_FILE")}"
MYSQL_BACKUP_USER="${MYSQL_BACKUP_USER:-root}"
MYSQL_ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:-$(read_env_value MYSQL_ROOT_PASSWORD "$ENV_FILE")}"
MYSQL_BACKUP_PASSWORD="${MYSQL_BACKUP_PASSWORD:-$MYSQL_ROOT_PASSWORD}"
BACKUP_DIR="${BACKUP_DIR:-$SCRIPT_DIR/../backups/mysql}"
RETENTION_DAYS="${RETENTION_DAYS:-30}"

: "${MYSQL_BACKUP_PASSWORD:?请设置 MYSQL_ROOT_PASSWORD 或 MYSQL_BACKUP_PASSWORD（deploy/.env.prod）}"
mkdir -p "$BACKUP_DIR"
umask 077

timestamp="$(date +%Y%m%d_%H%M%S)"
backup_file="$BACKUP_DIR/${MYSQL_DATABASE}_${timestamp}.sql.gz"
tmp_file="${backup_file}.tmp"

echo "starting backup: database=${MYSQL_DATABASE} container=${MYSQL_CONTAINER}"
if ! docker exec -e MYSQL_PWD="$MYSQL_BACKUP_PASSWORD" "$MYSQL_CONTAINER" \
    mysqldump -u"$MYSQL_BACKUP_USER" \
      --single-transaction --routines --triggers \
      --default-character-set=utf8mb4 \
      --databases "$MYSQL_DATABASE" \
    | gzip -9 > "$tmp_file"; then
  rm -f "$tmp_file"
  echo "backup failed: database=${MYSQL_DATABASE}" >&2
  exit 1
fi
mv "$tmp_file" "$backup_file"

# 保留 30 天，清理过期备份
find "$BACKUP_DIR" -type f -name "${MYSQL_DATABASE}_*.sql.gz" -mtime +"$RETENTION_DAYS" -print -delete

# 可选：上传对象存储（自备 ossutil/云 CLI 凭据，严禁在脚本中写死 AccessKey/Secret）
# if command -v ossutil >/dev/null 2>&1 && [[ -n "${OSS_BACKUP_URI:-}" ]]; then
#   ossutil cp "$backup_file" "${OSS_BACKUP_URI%/}/$(basename "$backup_file")"
# fi

echo "backup created: $backup_file"
