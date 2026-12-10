# tools/ddl — DDL 생성기와 검증 스크립트

설계 단계에서 `docs/db/ddl/`의 DDL 파일 4개를 만들고 검증하던 도구다. **개발이 시작되면 DB 구조의 원본은 Flyway 마이그레이션**이므로, 이 도구는 첫 마이그레이션을 만들 때와 설계 단계 결정을 다시 확인할 때만 쓴다. 새 변경은 이 도구가 아니라 새 마이그레이션 파일로 한다.

## 파일

| 파일 | 역할 |
|---|---|
| `gen.py` | 테이블·컬럼·FK·CHECK·인덱스 정의(원본). `out/asset_schema_postgresql.sql`(전체), `out/asset_schema_erdcloud_mysql.sql`(ERD 도구용) 생성 |
| `gen3.py` | `gen.py`를 읽어 제약을 핵심(v1, 26개 + 나중 마이그레이션이 건 35개 + 보강 제안 2건)과 나중(v2, 82개 + 보강 제안 9건)으로 나누고 `asset_v1_create.sql`, `asset_v2_constraints.sql`, `asset_prod_full.sql` 생성. 보강 제안 P1–P5(11건) 포함 |
| `proposals.sql` | 검증용: 전체 DDL에 보강 제안만 더한 것 |
| `verify.sh` | PostgreSQL 18에서 (v1 + v2) = 운영 최종본 = (전체 DDL + 제안), 그리고 v1 = Flyway V1~Vn 인지 카탈로그로 비교 |
| `test/run_check_tests.sh` | 점검 쿼리 C9–C15 시험: 정상 시험 데이터는 0행, 일부러 틀어 놓은 11가지는 모두 잡혀야 한다 |
| `test/c9_c15.sql`, `test/c9_c15_seed_uuid.sql` | 위 시험의 쿼리와 시험 데이터 |

## 사용

```bash
cd tools/ddl
python3 gen.py out && python3 gen3.py out          # out/ 에 DDL 생성
export PGHOST=localhost PGPORT=5432 PGUSER=postgres PGPASSWORD=...   # PostgreSQL 18
./verify.sh                    # IDENTICAL 세 번, tables 57 / columns 648
./test/run_check_tests.sh      # [정상] 0행, X1–X11 모두 결과 행 있음
```

- `verify.sh`·`run_check_tests.sh`는 검증용 DB(`dba`, `dbb`, `dbc`, `dbv1`, `dbfly`, `dbt`)를 지웠다 다시 만든다. 운영·개발 DB 서버에서 실행하지 않는다.
- Flyway V2~V37(중복 요청 응답 json, 세션 로그인 테이블, 원래 통화 금액 소수 4자리, 역할·권한 체계 #106, trash 스키마 삭제, 로그인 ID·역할 코드·이름을 삭제된 것까지 유니크, 권한 설명, 품목군 코드 유니크, Item Code 유니크, 사업자등록번호 유니크, 창고·위치 코드 유니크, 장비 시리얼 유니크, 기준일 테이블, 처리 번호 시퀀스·처리 날짜 인덱스, 시리얼 부분 검색 인덱스, 프로젝트 코드·거래처별 문서번호·문서 줄 번호 유니크, 거래 품목 소프트 삭제와 스탁 프로젝트, 장비 메모, 납품 번호 시퀀스·유니크, 입고 취소 장비를 뺀 시리얼 유니크, 승인·확인 요청의 승인자, 실사 번호 시퀀스·유니크·기준일 인덱스, 실사 범위의 창고·품목군(범위 유형 칸 삭제)과 반려 알림을 함께 받는 사람, 월 마감 상태·동작 값과 정합성 점검 열린 결과 유니크, 실사 조정 사유 코드(데이터만), 배정 값 목록·조건 제약과 보강 제안 P1·P2(배정), 배정 옮김 이력 동작·상대 배정, 배정 이력의 처리 묶음과 전환 상대 배정, 직납 취소 사유·납품일 인덱스, 구성 묶음 코드·구성품 유니크·묶음 납품 세트 수 검사·구성품 부족, 납품 회차 묶음 구성, 승인 대기 요청 줄·처리 상태 반려, 고객 반품 기록 취소, 대차 문서 값 목록·번호 유니크·시퀀스·승인 상태·기준일 전 대차·뺀 품목, 원장 줄의 대차 품목, 대차 정산 기록 값 목록·취소 사유·정산 수량 ≤ 받은·내보낸 수량·처리 묶음 출처 인덱스, 대차 문서의 승인 대기 동급 모델 정산 요청, 원장 줄의 거래 품목 인덱스)를 `gen.py`·`gen3.py`에 반영하고 다시 만들었다. 결과: 테이블 57, 컬럼 657, 외래 키 114, 핵심 제약 26 + 나중 마이그레이션이 건 제약·시퀀스·인덱스 55(`gen3.py`의 APPLIED) + 보강 제안 2(APPLIED_PROPOSALS), v2 제약 72 + 보강 제안 9. v1 = Flyway V1~V37, (v1 + v2) = 운영 최종본 = (전체 DDL + 제안)이 모두 같고 초기 데이터도 같다. 생성 결과는 `docs/db/ddl/`과 같다.
- 앞으로 Flyway에 DB 변경을 더하면 `gen.py`도 같이 고치고 다시 만든 뒤 `verify.sh`로 v1 = Flyway를 확인한다. 그래야 `docs/db/ddl/`이 지금 구조를 보여 준다.
