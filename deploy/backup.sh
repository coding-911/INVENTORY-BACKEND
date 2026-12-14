#!/usr/bin/env bash
# 백업 (ISS-10). 매일 cron으로: DB 덤프를 서버에 BACKUP_KEEP_DAYS일 남기고, DB 덤프와 첨부 폴더를 서버 밖 사본(BACKUP_COPY_DIR)에 복사한다
# 사용: ./backup.sh            DB·첨부 백업과 서버 밖 사본
#       ./backup.sh --db-only  DB만 (deploy.sh·restore.sh가 앱을 바꾸기 전에)
. "$(dirname "$0")/common.sh"

dir="$ASSET_HOME/backup/db"
mkdir -p "$dir"
file="$dir/asset-$(date +%Y%m%d-%H%M%S).dump"
compose exec -T db pg_dump -U asset -d asset -Fc > "$file.part"
mv "$file.part" "$file"
echo "DB 백업: $file ($(du -h "$file" | cut -f1))"
find "$dir" -name 'asset-*.dump' -mtime +"${BACKUP_KEEP_DAYS:-14}" -delete

[ "${1:-}" = "--db-only" ] && exit 0

copy="${BACKUP_COPY_DIR:-}"
if [ -z "$copy" ] || [ ! -d "$copy" ]; then
  echo "경고: 서버 밖 사본을 만들지 못했습니다. BACKUP_COPY_DIR($copy)가 비었거나 없습니다(NAS가 붙어 있는지 봅니다)." >&2
  exit 1
fi
command -v rsync >/dev/null || { echo "rsync가 없습니다. 서버에 설치합니다(README.md 처음 설치)." >&2; exit 1; }
mkdir -p "$copy/db" "$copy/files"
rsync -a "$dir/" "$copy/db/"
# 첨부는 떼어도 파일을 지우지 않으므로(#104) 사본에서도 지우지 않고 더하기만 한다
rsync -a "$ASSET_HOME/files/" "$copy/files/"
find "$copy/db" -name 'asset-*.dump' -mtime +"${BACKUP_COPY_KEEP_DAYS:-90}" -delete
echo "서버 밖 사본: $copy"
