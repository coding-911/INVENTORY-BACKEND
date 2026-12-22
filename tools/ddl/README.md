# tools/ddl — DDL 생성기와 검증 스크립트

설계 단계에서 `docs/db/ddl/`의 DDL 파일 4개를 만들고 검증하던 도구다. **개발이 시작되면 DB 구조의 원본은 Flyway 마이그레이션**이므로, 이 도구는 첫 마이그레이션을 만들 때와 설계 단계 결정을 다시 확인할 때만 쓴다. 새 변경은 이 도구가 아니라 새 마이그레이션 파일로 한다.

## 파일

| 파일 | 역할 |
|---|---|
| `gen.py` | 테이블·컬럼·FK·CHECK·인덱스 정의(원본). `out/asset_schema_postgresql.sql`(전체), `out/asset_schema_erdcloud_mysql.sql`(ERD 도구용) 생성 |
| `gen3.py` | `gen.py`를 읽어 제약을 핵심(v1, 26개 + 나중 마이그레이션이 건 83개 + 보강 제안 5건)과 나중(v2, 47개 + 보강 제안 6건)으로 나누고 `asset_v1_create.sql`, `asset_v2_constraints.sql`, `asset_prod_full.sql` 생성. 보강 제안 P1–P5(11건) 포함 |
| `proposals.sql` | 검증용: 전체 DDL에 보강 제안만 더한 것 |
| `verify.sh` | PostgreSQL 18에서 (v1 + v2) = 운영 최종본 = (전체 DDL + 제안), 그리고 v1 = Flyway V1~Vn 인지 카탈로그로 비교 |
| `test/run_check_tests.sh` | 점검 쿼리 C9–C15 시험: 정상 시험 데이터는 0행, 일부러 틀어 놓은 11가지는 모두 잡혀야 한다 |
| `test/c9_c15.sql`, `test/c9_c15_seed_uuid.sql` | 위 시험의 쿼리와 시험 데이터 |

## 사용

```bash
cd tools/ddl
python3 gen.py out && python3 gen3.py out          # out/ 에 DDL 생성
export PGHOST=localhost PGPORT=5432 PGUSER=postgres PGPASSWORD=...   # PostgreSQL 18
./verify.sh                    # IDENTICAL 세 번, tables 60 / columns 682
./test/run_check_tests.sh      # [정상] 0행, X1–X11 모두 결과 행 있음
```

- `verify.sh`·`run_check_tests.sh`는 검증용 DB(`dba`, `dbb`, `dbc`, `dbv1`, `dbfly`, `dbt`)를 지웠다 다시 만든다. 운영·개발 DB 서버에서 실행하지 않는다.
- 지금 `gen.py`·`gen3.py`는 Flyway V1~V47과 같다: 테이블 60, 컬럼 682, 외래 키 118, 핵심 제약 26 + 나중 마이그레이션이 건 제약·시퀀스·인덱스 83(`gen3.py`의 APPLIED) + 보강 제안 5(APPLIED_PROPOSALS), v2 제약 47 + 보강 제안 6. 생성 결과는 `docs/db/ddl/`과 같다.
- 앞으로 Flyway에 DB 변경을 더하면 `gen.py`도 같이 고치고 다시 만든 뒤 `verify.sh`로 v1 = Flyway를 확인한다. 그래야 `docs/db/ddl/`이 지금 구조를 보여 준다.
