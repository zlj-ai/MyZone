#!/usr/bin/env bash
# MyZone 一键生成 .env(全部随机密钥)
# 用法:bash scripts/gen-env.sh   (已存在 .env 时需加 --force 覆盖)
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f .env ] && [ "${1:-}" != "--force" ]; then
  echo ".env 已存在。如需重新生成并覆盖,请运行:bash scripts/gen-env.sh --force"
  echo "(覆盖后原有的 MySQL 数据仍可用,但 MinIO/JWT/根密钥会变化,请谨慎!)"
  exit 1
fi

require_openssl() {
  if ! command -v openssl >/dev/null 2>&1; then
    echo "未找到 openssl。请手动生成各密钥后编辑 .env(参见 .env.example 内注释)。"
    exit 1
  fi
}
require_openssl

cat > .env <<EOF
# ============ MyZone 配置(由 scripts/gen-env.sh 自动生成 $(date '+%Y-%m-%d %H:%M')) ============
# ⚠ 本文件含全部密钥,已在 .gitignore 中排除,请自行备份到安全位置!

MYSQL_ROOT_PASSWORD=$(openssl rand -base64 18 | tr -d '/+=' | head -c 20)
MYSQL_PASSWORD=$(openssl rand -base64 18 | tr -d '/+=' | head -c 20)

MINIO_ACCESS_KEY=myzone-$(openssl rand -hex 4)
MINIO_SECRET_KEY=$(openssl rand -base64 24 | tr -d '/+=' | head -c 32)

MYZONE_JWT_SECRET=$(openssl rand -hex 32)

# 根加密密钥:32 字节随机数的 base64。⚠ 务必备份本文件,丢失 = 所有文件无法解密!
MYZONE_MASTER_KEY=$(openssl rand -base64 32)

MYZONE_PORT=${MYZONE_PORT:-80}
MYZONE_FFMPEG_PATH=${MYZONE_FFMPEG_PATH:-ffmpeg}
EOF

chmod 600 .env 2>/dev/null || true
echo "已生成 .env(含全部随机密钥)。"
echo "请立即备份本文件到安全位置;然后运行:docker compose up -d --build"
