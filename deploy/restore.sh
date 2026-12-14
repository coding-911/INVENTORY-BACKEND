#!/usr/bin/env bash
# DB 복원. 사용: sudo ./restore.sh /srv/asset/backup/db/asset-YYYYMMDD-HHMMSS.dump
# 지금 DB를 통째로 그 백업으로 바꾼다. 바꾸기 전 상태도 백업해 둔다. 첨부 폴더 복원은 README.md
. "$(dirname "$0")/common.sh"

dump="${1:-}"
if [ -z "$dump" ] || [ ! -f "$dump" ]; then
  echo "사용: sudo ./restore.sh <백업 파일(.dump)>" >&2
  exit 1
fi
read -r -p "지금 DB를 $(basename "$dump")로 바꿉니다. 계속하려면 '복원'을 입력하세요: " answer
[ "$answer" = "복원" ] || { echo "그만둡니다."; exit 1; }

./backup.sh --db-only
compose stop app
compose exec -T db dropdb -U asset asset
compose exec -T db createdb -U asset asset
compose exec -T db pg_restore -U asset -d asset --no-owner < "$dump"
compose start app
wait_healthy
echo "복원 끝: $(basename "$dump")"
