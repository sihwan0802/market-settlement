#!/bin/bash
# DB를 압축 백업하고 7일 지난 파일은 지운다. 배포 직전과 매일 04:00(UTC, 한국 13:00)에 실행된다.
# 복원 방법은 docs/deploy.md
set -euo pipefail
umask 077   # 백업에는 회원 정보가 들어 있다
cd "$(dirname "$0")/.."
dir=${BACKUP_DIR:-/home/ubuntu/backups}
mkdir -p "$dir"
file="$dir/market-$(date +%Y%m%d-%H%M%S).sql.gz"
docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' </dev/null | gzip > "$file.tmp"
mv "$file.tmp" "$file"
find "$dir" -name 'market-*.sql.gz*' -mtime +7 -delete
echo "backup $file"
