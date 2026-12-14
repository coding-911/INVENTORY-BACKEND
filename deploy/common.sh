# deploy.sh·backup.sh·restore.sh가 함께 쓰는 것. 직접 실행하지 않는다
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  echo "deploy/.env가 없습니다. .env.example을 .env로 복사하고 값을 채우세요(README.md)" >&2
  exit 1
fi
set -a
. ./.env
set +a
ASSET_HOME=${ASSET_HOME:-/srv/asset}

compose() { docker compose --env-file .env -f compose.yml "$@"; }

# 앱이 켜져 상태 확인이 UP이 될 때까지 기다린다(최대 3분). Nginx 컨테이너 안에서 앱을 부른다(앱 포트는 밖에 열지 않는다)
wait_healthy() {
  for _ in $(seq 1 90); do
    if compose exec -T web wget -qO- http://app:8080/actuator/health 2>/dev/null | grep -q '"UP"'; then
      echo "앱이 켜졌습니다."
      return 0
    fi
    sleep 2
  done
  echo "앱이 3분 안에 켜지지 않았습니다. 최근 로그:" >&2
  compose logs --tail=80 app >&2
  return 1
}
