# 운영 서버 설치·배포·백업

사내 리눅스 서버 한 대에 Docker Compose로 DB(PostgreSQL 18)·앱·Nginx를 띄운다(docs/dev/tech-stack.md 3절). 명령은 이 폴더에서 `sudo`로 실행한다.
비밀 값(DB·첫 관리자 비밀번호, 인증서 키)은 서버의 `.env`·`/srv/asset/certs`에만 둔다. Git이나 메신저로 보내지 않는다.

## 처음 설치

1. 서버에 Docker Engine과 Compose v2, `rsync`, `openssl`을 설치한다.
2. GitHub Actions "Release" 결과물 두 개를 내려받아 서버로 복사한다: 백엔드(`asset-backend-X.Y.Z.tar.gz`와 이 `deploy/` 폴더), 프론트(`asset-frontend-X.Y.Z.tar.gz`).
3. `deploy/`를 `/srv/asset/deploy`에 두고 `.env.example`을 `.env`로 복사해 채운다. `chmod 600 .env`.
4. 인증서: 회사 인증서를 `/srv/asset/certs/server.crt`(중간 인증서까지 이어 붙인 것)·`server.key`로 둔다. 아직 없으면 `./make-self-signed-cert.sh <서버 주소>`로 임시 인증서를 만든다(브라우저가 경고를 보인다).
5. `./deploy.sh asset-backend-X.Y.Z.tar.gz asset-frontend-X.Y.Z.tar.gz`. 앱이 켜지면 `https://<서버 주소>`에서 `.env`의 첫 관리자로 로그인하고 비밀번호를 바꾼다.
6. 백업 cron을 건다: `sudo crontab -e`에 `30 2 * * * /srv/asset/deploy/backup.sh >> /srv/asset/backup/backup.log 2>&1`.

## 배포

`main`에서 `vX.Y.Z` 태그를 올리면 각 저장소의 Release가 이미지 파일을 만든다. 서버에서 `./deploy.sh <이미지 파일>`(바뀐 쪽만 줘도 된다).
deploy.sh는 이미지를 넣고 → DB를 백업하고 → 새 버전으로 띄우고 → 앱 상태 확인을 기다린다. 이미지 파일은 `/srv/asset/releases`에 종류마다 최근 5개를 남긴다.

## 되돌리기

- 프론트, 또는 DB 마이그레이션이 없는 백엔드: `./deploy.sh /srv/asset/releases/<이전 버전 파일>`.
- 마이그레이션이 있던 백엔드: 마이그레이션은 되돌리지 않으므로 배포 직전 백업으로 복원한다. 복원하면 배포 뒤에 입력한 데이터는 없어진다.

  **`restore.sh`부터 실행하지 않는다.** `restore.sh`는 끝에 지금 컨테이너의 앱을 켠다. 새 버전인 채로 복원하면 앱이 켜지면서 마이그레이션을 다시 적용한다. 아래 순서대로 앱을 먼저 이전 버전으로 바꾼다.

  1. 이전 이미지를 넣는다: `docker load -i /srv/asset/releases/<이전 백엔드 파일>`
  2. `.env`의 `APP_VERSION`을 이전 버전으로 고친다.
  3. 앱을 켜지 않고 컨테이너만 이전 버전으로 바꾼다: `docker compose up --no-start app`. 이때부터 복원이 끝날 때까지 서비스가 멈춘다.
  4. 배포 직전 백업으로 복원한다: `./restore.sh /srv/asset/backup/db/<배포 직전 파일>.dump`. 이전 버전 앱이 켜진다.
  5. `docker compose ps`로 앱이 이전 버전인지 본다. 프론트도 함께 배포했으면 `./deploy.sh /srv/asset/releases/<이전 프론트 파일>`로 되돌린다.

  백업 파일은 시각을 보고 고른다. `deploy.sh`와 `restore.sh`는 실행할 때마다 백업을 만들므로, 배포를 여러 번 시도했으면 가장 최근 파일이 아니라 **처음 시도하기 직전** 파일이다.

## 백업·복원 (ISS-10)

- 매일 02:30 `backup.sh`: DB 덤프를 `/srv/asset/backup/db`에 `BACKUP_KEEP_DAYS`일(14) 남기고, DB 덤프와 첨부 폴더를 `BACKUP_COPY_DIR`(서버 밖 NAS 등)에 복사한다. 사본의 DB 덤프는 `BACKUP_COPY_KEEP_DAYS`일(90) 남긴다. 첨부는 떼어도 지우지 않으므로 사본에서도 지우지 않는다.
- `BACKUP_COPY_DIR`가 비었거나 붙어 있지 않으면 실패(종료 코드 1)로 끝난다. `backup.log`를 본다.
- DB 복원: `./restore.sh <덤프 파일>`. 지금 DB를 통째로 바꾸기 전에 지금 상태도 백업한다.
- 첨부 복원(서버 디스크를 잃었을 때): `rsync -a <BACKUP_COPY_DIR>/files/ /srv/asset/files/` 뒤 `chown -R 10001:10001 /srv/asset/files`.
- 복원은 처음 설치한 뒤 한 번 시험해 둔다.

## 확인

- 상태: `docker compose ps`, 로그: `docker compose logs -f app`(한 줄 JSON, 오류 응답의 traceId로 찾는다).
- 로그인 시도는 Nginx가 IP마다 1분에 5번(연속 5번까지 더)으로 막는다. 넘으면 잠시 기다린다.
