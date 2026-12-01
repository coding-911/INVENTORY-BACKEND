# docs — 개발용 설계 문서 (노션 사본)

- 내보낸 날짜: **2026-11-24**
- **노션이 원본이다.** 이 폴더는 노션 설계·규칙 문서의 사본이다. 저장소에 함께 올려 코드 작성과 PR 검토의 근거로 쓴다. 설계가 바뀌면 노션과 이 폴더를 함께 고친다. 노션과 다르면 노션을 따르고, 차이를 발견하면 작업을 멈추고 알린다.
- 백엔드 저장소의 사본이다. 프론트엔드 저장소(`../frontend/docs/`)에도 API·권한 문서 사본이 있다. 다시 내보낼 때 두 곳을 같이 고친다.
- 노션 허브: https://app.notion.com/p/408b82ca31e58069b467c00b694e7eee

## 구성

| 파일 | 노션 원본 | 담긴 내용 |
|---|---|---|
| `api/api-spec.md` | API 명세서 | 공통 규칙 1.1–1.15(경로, 인증, 응답 형식, 오류 코드, 중복 요청 키, version, 목록, 표기, 검사 순서, 단계별 오류 코드, UUID, 비밀번호 변경, 첨부), 응답 객체 |
| `api/api-list.md` | API 목록 (데이터베이스) | API 151개 색인: 단계·모듈·메서드·경로·권한 조건·금액 필드·중복 요청 키·관련 INV·노션 행 링크 |
| `api/rows/` | API 목록의 각 행 | **비어 있음 — 아래 "API 행 본문" 참고** |
| `db/table-definition.md` | 테이블 정의서 | 스키마별 테이블·컬럼·제약 설명, DDL 파일 안내, 변경 기록 |
| `db/ddl/` | 테이블 정의서 첨부 | `asset_v1_create.sql`(개발·테스트 첫 생성), `asset_v2_constraints.sql`(서비스 테스트 후 제약 추가), `asset_prod_full.sql`(운영 최종본), `asset_schema_erdcloud_mysql.sql`(ERD 도구용, 개발에 쓰지 않음) |
| `db/check_queries_C9_C15.sql` | 불변 조건 목록 10절 | 정합성 점검 쿼리 C9–C15 (C1–C8은 `rules/invariants.md` 10절) |
| `db/erdcloud/` | — | ERDCloud 반영 작업 지시서 (ERD 도구 작업용, 개발과 무관) |
| `rules/ledger-rules.md` | 재고 원장 처리 규칙 | 처리 유형, 원장 기록 방식, 확정 사항 #1–#106 |
| `rules/invariants.md` | 불변 조건 목록 | INV-01–88, 강제 위치, DDL 보강 제안 P1–P5, 점검 쿼리 C1–C15, 테스트 규칙 |
| `rules/permissions.md` | 권한 매트릭스 | 권한 13개와 근거, 역할과 기본 역할 6개, 역할 규칙, 조건 표기, 기본과 다른 API, 같은 API 안 권한별 규칙 |
| `dev/directory-structure.md` | 디렉토리 구조 | 저장소·패키지 구조, 모듈 목록, 모듈 안 DDD 계층(web·application·domain·infrastructure), 의존 규칙, Flyway 파일 이름 |
| `dev/tech-stack.md` | 백엔드 기술 스택 | 버전, 쓰지 않는 기술, 실행 구성, 배포 |
| `dev/conventions.md` | 개발 컨벤션 | Lombok·DTO·MapStruct·엔티티·조회·트랜잭션·오류·날짜·테스트·Git 규칙 |
| `adr/adr-19-ddd-layers.md` | 기술적 의사 결정 ADR-19 | 모듈 안 DDD 계층(web·application·domain·infrastructure), 저장소를 domain 인터페이스와 infrastructure 구현으로 나눈 이유, 조회 방법(Specification 제외)과 MapStruct 범위(View → 응답만), LayerRulesTest |
| `adr/adr-17-session-login.md` | 기술적 의사 결정 ADR-17 | 인증 방식(세션 로그인)으로 바꾼 원인, 로그인 화면 위치·세션 저장·수명·쿠키·CSRF·권한 반영·첫 관리자의 후보와 이유 (2026-11-25) |

변환하면서 바뀐 것: 노션의 글자 색(파란 글씨 = 정의서 v1.1 이후 새로 정한 내용)은 없어졌다. 노션 링크는 그대로 남아 있다.

## API 행 본문 (직접 내보내기 필요)

API 151개 각각의 요청·응답·오류·"하고 나면 바뀌는 것"은 노션 **API 목록** 데이터베이스의 행 페이지에 있다. `api-list.md`에는 색인과 링크만 있다.

- Claude Code에 Notion 연결(MCP)이 있으면 `api-list.md`의 링크로 직접 읽는다.
- 없으면 노션에서 내보내 `api/rows/`에 넣는다: API 명세서 페이지 → API 목록 데이터베이스 열기 → ⋯ → 내보내기 → 형식 "Markdown & CSV", "하위 페이지 포함" → 받은 zip을 풀어 `api/rows/`에 넣는다.

## 다시 내보낼 때

결정이 바뀌어 노션을 고치면, 바뀐 문서만 다시 내보내고 이 파일의 날짜를 고친다. 개발이 시작된 뒤 DB 구조의 원본은 저장소의 Flyway 마이그레이션이다(`db/ddl/`은 첫 마이그레이션의 출처로만 남는다).

## 노션에만 있는 참고 문서

필요할 때 노션에서 직접 본다: 기술적 의사 결정(ADR-1–18. 인증 방식 ADR-17만 `adr/adr-17-session-login.md`에 사본을 둔다), 검수 시나리오(AT-01–21), 요구사항, 기능별 가이드, 협의 이슈.
