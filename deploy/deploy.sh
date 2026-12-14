#!/usr/bin/env bash
# 배포 (docs/dev/tech-stack.md 3.1). 사용: sudo ./deploy.sh asset-backend-1.2.0.tar.gz [asset-frontend-1.2.0.tar.gz]
# 이미지 파일을 하나만 주면 그쪽만 바꾼다. 되돌리기도 같은 방법으로 이전 버전 파일을 준다(README.md)
. "$(dirname "$0")/common.sh"

if [ $# -eq 0 ]; then
  echo "사용: sudo ./deploy.sh asset-backend-X.Y.Z.tar.gz [asset-frontend-X.Y.Z.tar.gz]" >&2
  exit 1
fi

# 서버 폴더. 첨부 폴더는 앱 이미지의 사용자(10001)가 쓴다
mkdir -p "$ASSET_HOME"/{db,files,certs,backup/db,releases}
chown 10001:10001 "$ASSET_HOME/files"
if [ ! -f "$ASSET_HOME/certs/server.crt" ] || [ ! -f "$ASSET_HOME/certs/server.key" ]; then
  echo "$ASSET_HOME/certs에 server.crt·server.key가 없습니다(README.md 인증서)." >&2
  exit 1
fi

set_env() {
  if grep -q "^$1=" .env; then sed -i "s|^$1=.*|$1=$2|" .env; else echo "$1=$2" >> .env; fi
}

# 1. 이미지 넣기. 아직 돌고 있는 앱에는 영향이 없다
declare -A next
for tar in "$@"; do
  ref=$(docker load -i "$tar" | sed -n 's/^Loaded image: //p' | tail -1)
  case "${ref%%:*}" in
    asset-backend) next[APP_VERSION]=${ref##*:} ;;
    asset-frontend) next[WEB_VERSION]=${ref##*:} ;;
    *) echo "모르는 이미지입니다: $tar ($ref)" >&2; exit 1 ;;
  esac
  [ "$(realpath "$tar")" = "$(realpath -m "$ASSET_HOME/releases/$(basename "$tar")")" ] || cp "$tar" "$ASSET_HOME/releases/"
  echo "이미지: $ref"
done
for key in APP_VERSION WEB_VERSION; do
  [ -n "${next[$key]:-}" ] || [ -n "${!key:-}" ] || { echo "$key가 없습니다. 첫 배포에는 백엔드·프론트 이미지를 둘 다 줍니다." >&2; exit 1; }
done

# 2. 앱을 바꾸기 전에 DB 백업. 마이그레이션은 되돌리지 않으므로 되돌릴 때 이 백업으로 복원한다
if [ -n "$(compose ps -q --status running db 2>/dev/null)" ]; then
  ./backup.sh --db-only
fi

# 3. 새 버전으로 띄우기
for key in "${!next[@]}"; do set_env "$key" "${next[$key]}"; done
set -a; . ./.env; set +a
compose up -d --remove-orphans
wait_healthy || { echo "배포가 끝나지 않았습니다. 되돌리기는 README.md를 봅니다." >&2; exit 1; }

# 4. 서버에 남기는 이미지 파일은 종류마다 최근 5개
for name in asset-backend asset-frontend; do
  ls -1t "$ASSET_HOME/releases/$name"-*.tar.gz 2>/dev/null | tail -n +6 | xargs -r rm -f
done
echo "배포 끝: 백엔드 $APP_VERSION, 프론트 $WEB_VERSION"
