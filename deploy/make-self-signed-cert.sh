#!/usr/bin/env bash
# 회사 인증서가 없을 때 쓰는 자체 서명 인증서. 사용: sudo ./make-self-signed-cert.sh <서버 주소(이름 또는 IP)>
# 브라우저가 처음 들어올 때 경고를 보인다. 회사 인증서를 받으면 같은 이름(server.crt·server.key)으로 바꾸고 web을 다시 켠다
. "$(dirname "$0")/common.sh"

host="${1:-}"
[ -n "$host" ] || { echo "사용: sudo ./make-self-signed-cert.sh <서버 주소>" >&2; exit 1; }
if [[ "$host" =~ ^[0-9.]+$ ]]; then san="IP:$host"; else san="DNS:$host"; fi
mkdir -p "$ASSET_HOME/certs"
openssl req -x509 -newkey rsa:2048 -nodes -days 825 -subj "/CN=$host" -addext "subjectAltName=$san" \
  -keyout "$ASSET_HOME/certs/server.key" -out "$ASSET_HOME/certs/server.crt"
chmod 600 "$ASSET_HOME/certs/server.key"
echo "만들었습니다: $ASSET_HOME/certs/server.crt (825일)"
