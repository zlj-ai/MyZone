#!/usr/bin/env bash
#
# 一次性迁移:v1.7 之前容器时区为 UTC,库中写入的时间比本地时间慢 HOURS 小时。
# v1.7 起 compose 为后端与 MySQL 配置了 TZ,新旧记录的时间会相差 HOURS 小时。
# 本脚本把「UTC 时期」的行(创建于切换时刻之前)整体前移 HOURS 小时,使全部时间统一为本地时间。
#
# 判定规则(按行):
#   - 行的时期由 created_at 决定:created_at < BOUNDARY 即 UTC 时期
#   - UTC 时期的行中,自身值 >= BOUNDARY 的列(切换后才写入,如 updated_at)保持不变
#   - 到期时间这类「按创建时刻推算」的列,只要所属行是 UTC 时期就一并前移
#
# 用法(在项目根目录执行,需 compose 已启动):
#   bash scripts/migrate-utc-timestamps.sh                      # 预览:列出各表受影响的行数
#   bash scripts/migrate-utc-timestamps.sh --apply              # 执行;原值先备份到 data/timestamp-backup/<时间>/
#   bash scripts/migrate-utc-timestamps.sh --apply --hours 8 --boundary "2026-12-05 21:14:07"
#
# BOUNDARY:切换到 v1.7 的时刻,用本地时间表示(本次开发环境为 2026-12-05 21:14:07)。
# 备份文件只含主键与时间列,可用于核对或还原。
#
# ⚠ 每个环境只能执行一次:迁移后旧记录的 created_at 仍早于 BOUNDARY,重复执行会再次前移!
#
set -euo pipefail

HOURS=8
BOUNDARY="2026-12-05 21:14:07"
APPLY=0
FORCE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --apply) APPLY=1 ;;
    --force) FORCE=1 ;;
    --hours) HOURS="$2"; shift ;;
    --boundary) BOUNDARY="$2"; shift ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "未知参数: $1(用 --help 查看用法)"; exit 1 ;;
  esac
  shift
done

cd "$(dirname "$0")/.."

# 密码只在容器内读取,不落到命令行输出
run() { docker compose exec -T mysql sh -c "mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" myzone -N -B -e \"$1\"" 2>/dev/null; }

# 表|仅当自身值早于 BOUNDARY 时前移的列|所属行为 UTC 时期就前移的列
TABLES="user:updated_at: file_info:updated_at,deleted_at: invite_code:used_at: upload_task:updated_at: share::expire_at"

total=0
echo "时区迁移:前移 ${HOURS} 小时,分界时刻 ${BOUNDARY}"
for spec in $TABLES; do
  IFS=: read -r table conditional always <<< "$spec"
  n=$(run "select count(*) from ${table} where created_at < '${BOUNDARY}'")
  total=$((total + n))
  range=$(run "select ifnull(min(created_at), '-'), ifnull(max(created_at), '-') from ${table} where created_at < '${BOUNDARY}'" | tr '\t' ' ~ ')
  printf '  %-13s UTC 时期记录 %3d 条  (%s)\n' "$table" "$n" "$range"
done

if [ "$APPLY" -ne 1 ]; then
  echo "共 ${total} 条记录待迁移(预览)。确认无误后加 --apply 执行。"
  exit 0
fi

backup_root="data/timestamp-backup"
# 防重复执行:已有迁移备份目录说明本环境很可能已迁移过
if [ "$FORCE" -ne 1 ] && ls -d "${backup_root}"/*/ >/dev/null 2>&1; then
  echo "检测到 ${backup_root}/ 下已有迁移备份,本环境可能已执行过迁移(重复执行会再次前移旧记录)。"
  echo "确认确实需要重跑(例如上次中途中断)请加 --force。"
  exit 1
fi

backup_dir="${backup_root}/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$backup_dir"

echo "开始迁移,原值备份到 ${backup_dir}/"
for spec in $TABLES; do
  IFS=: read -r table conditional always <<< "$spec"
  cols="created_at"
  [ -n "$conditional" ] && cols="${cols},${conditional}"
  [ -n "$always" ] && cols="${cols},${always}"

  # 备份:主键 + 全部时间列
  run "select id, ${cols} from ${table}" > "${backup_dir}/${table}.tsv"

  sets="created_at = created_at + INTERVAL ${HOURS} HOUR"
  IFS=',' read -ra arr <<< "$conditional"
  for col in "${arr[@]}"; do
    [ -z "$col" ] && continue
    sets="${sets}, ${col} = if(${col} is null or ${col} >= '${BOUNDARY}', ${col}, ${col} + INTERVAL ${HOURS} HOUR)"
  done
  IFS=',' read -ra arr <<< "$always"
  for col in "${arr[@]}"; do
    [ -z "$col" ] && continue
    sets="${sets}, ${col} = if(${col} is null, null, ${col} + INTERVAL ${HOURS} HOUR)"
  done

  affected=$(run "update ${table} set ${sets} where created_at < '${BOUNDARY}'; select row_count()")
  echo "  ${table}: 已迁移 ${affected} 条"
done
echo "完成。"
