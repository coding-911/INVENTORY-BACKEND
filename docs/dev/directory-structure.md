# 디렉토리 구조

> 원본(노션): https://app.notion.com/p/408b82ca31e5802da847f03723e75a89  
> 내보낸 날짜: 2026-11-24. **노션이 원본이다.** 이 파일과 노션이 다르면 노션을 따른다.

> 🧱 Spring Boot **모듈형 모놀리스**. 업무 도메인별로 패키지(모듈)를 나누고, 모듈 간 의존 규칙은 Spring Modulith 테스트로 강제한다. 근거: [Spring Boot + 모듈형 모놀리스 채택](https://app.notion.com/p/408b82ca31e581648affd2bdab8c7380)

## 1. 저장소 최상위

```txt
자산관리/                    로컬 작업 폴더 (Git 저장소 아님)
├── CLAUDE.md                작업 폴더 안내: 저장소가 둘이고 어디서 무엇을 하는지
└── workspace/
    ├── backend/             ★ 백엔드 저장소 (GitHub, 이 문서)
    │   ├── CLAUDE.md        백엔드 규칙·명령·문서 안내 (로컬 전용, Git에 올리지 않음)
    │   ├── docs/            노션 설계 문서 사본, DDL, 점검 쿼리
    │   ├── tools/ddl/       DDL 생성·검증 도구 (설계 단계 참고용)
    │   ├── docker/          compose.local.yml(개발 PC PostgreSQL), .env.example(비밀번호 틀, .env는 Git 제외)
    │   ├── deploy/          운영 서버 compose.yml·.env.example·deploy.sh·backup.sh·restore.sh·README.md (백엔드 기술 스택 3.1)
    │   ├── Dockerfile       앱 이미지(Release 워크플로만 만든다)
    │   └── build.gradle.kts, src/ …   (2절)
    └── frontend/            프론트엔드 저장소 (GitHub) React + TypeScript + Vite
        ├── CLAUDE.md        (프론트 개발 시작 때 만든다. 로컬 전용, Git에 올리지 않음)
        ├── docs/            프론트에 필요한 노션 문서 사본 (API·권한)
        ├── deploy/nginx.conf 운영 Nginx 설정(HTTPS·/api 전달·로그인 시도 제한)
        └── Dockerfile       화면 이미지 = Nginx + 빌드 결과
```

2026-11-24 변경: 백엔드와 프론트엔드는 **Git 저장소를 따로** 둔다. 로컬에서는 작업 폴더의 `workspace/` 아래에 두 저장소를 나란히 둔다. 각 저장소는 자기 `docs/`를 가진다(노션이 원본, docs는 사본). 이 문서의 나머지 경로(`backend/…`)는 백엔드 저장소 최상위 기준이다.

배포: 두 저장소가 각자 이미지(`asset-backend`, `asset-frontend` = Nginx + 화면 빌드 결과)를 만들고, 서버 compose·배포 스크립트는 백엔드 `deploy/` 하나에 둔다. Nginx 설정은 화면과 함께 바뀌므로 프론트 이미지에 넣는다.

## 2. backend 전체 구조

> ℹ️ **기본 패키지:`kr.co.unipoint.asset`(확정)**<br>회사 도메인 [unipoint.co.kr](http://unipoint.co.kr)을 거꾸로 쓴 뒤 시스템명 asset을 붙였다. 조직 개편과 취급 제품 확장에 대비해 팀 이름과 제조사 이름(vertiv)은 넣지 않는다.

```txt
backend/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/
└── src/
    ├── main/
    │   ├── java/kr/co/unipoint/asset/
    │   │   ├── AssetApplication.java
    │   │   ├── common/          공통: 감사 컬럼, 예외, 응답 형식, 중복 요청 키
    │   │   ├── user/            사용자·역할·로그인
    │   │   ├── product/         제품 마스터, 구성 묶음
    │   │   ├── warehouse/       창고·보관 위치
    │   │   ├── inventory/       ★ 재고 원장 (처리 묶음, 원장, 재고 조회)
    │   │   ├── equipment/       시리얼 개별 장비, 보증
    │   │   ├── partner/         거래처·담당자
    │   │   ├── project/         프로젝트, 매입·매출·선발주 문서, 비교
    │   │   ├── allocation/      스탁·프로젝트 배정
    │   │   ├── delivery/        발주·입고 잔량, 납품, 직납
    │   │   ├── loan/            차입·대여 (대차)
    │   │   ├── cost/            원가·판매 금액·마진
    │   │   ├── importing/       증빙 첨부 (5단계, PDF 읽기는 보류)
    │   │   ├── dashboard/       홈 집계, 프로젝트 진행표 (읽기 전용)
    │   │   └── admin/           승인·확인 대기함, 알림, 정합성 점검 (2026-11-23 추가)
    │   └── resources/
    │       ├── application.yml
    │       ├── application-local.yml
    │       ├── application-prod.yml
    │       └── db/migration/    Flyway SQL
    └── test/
        └── java/kr/co/unipoint/asset/
            ├── ModularityTest.java
            ├── LayerRulesTest.java
            ├── support/         Testcontainers 공통 설정, 테스트 데이터 빌더
            ├── inventory/       모듈별 테스트 (패키지 구조 동일)
            └── ...
```

## 3. 모듈 목록

| 모듈 | 역할 | 주요 요구사항 | DB 스키마 | 개발 단계 |
| --- | --- | --- | --- | --- |
| common | 감사 컬럼, 공통 예외·응답, 중복 요청 키, 시간 처리. 모든 모듈이 쓰는 공유 모듈로 지정(`@Modulithic(sharedModules = "common")`). 2026-11-23 shared에서 이름 변경 | NFR-04, NFR-06 | common (중복 요청 키 테이블만, 2026-11-23) | 1 |
| user | 사용자, 역할, 로그인(세션), 금액 접근 권한 | NFR-08, COST-04 | auth | 1 |
| product | 제품 마스터, 품목군, 시리얼 관리 여부, 구성 묶음 | PROD-01~05, KIT-01 | product | 1 |
| warehouse | 창고, 보관 위치 | WH-01 | warehouse | 1 |
| partner | 고객사·공급사, 담당자 | PARTY-01~02 | partner | 1 |
| inventory | 처리 묶음, 원장, 입출고·이동·실사 조정·취소/정정, 현재 재고 | WH-02~07, WH-09, HIST-01~02, NFR-02~05 | inventory | 2 |
| equipment | 시리얼 장비, 상태 전이, 이동 이력, 보증 | ASSET-01~04 | equipment | 2 / 4 |
| project | 프로젝트, 거래 문서(매입·매출·선발주), 품목, 비교·복사, 삭제한 거래 문서 되살리기 | PRJ-01~05, PO-01~05, CMP-01~04 | project | 2 / 3 (프로젝트·거래 문서 등록·조회는 2단계, 2026-11-23) |
| allocation | 공용 스탁·프로젝트 배정, 예정 배정, 배정 가능 수량 | ALLOC-01~04 | allocation | 3 |
| delivery | 발주·입고 잔량, 납품 회차, 부분 납품, 직납 | DEL-01~04, WH-08 | delivery | 2 / 3 (발주 입고·창고 출고는 2단계, 2026-11-23) |
| loan | 차입·대여 문서, 정산(현물·거래 전환·원물 반환)과 정산 기록, 차입·대여 잔량, 삭제한 대차 문서 되살리기 | 재고 원장 처리 규칙 13절 | loan | 3 |
| cost | 매입 원가, 판매 금액, 마진, 부대비용, 통화, 대여료 | COST-01~03 | cost | 4 |
| dashboard | 홈 프로젝트 수·품목군별 재고 집계, 프로젝트 진행표(제품별 거래 품목·처리 수·활성 배정 합) (조회 전용) | UI-02~03 | — | 4 |
| importing | 증빙 첨부 파일(올리기·목록·열기·삭제)과 서버 디스크 저장. PDF 읽기(추출·확인 후 저장)는 보류 (2026-11-24, #104) | PO-02~03 | importing | 5 |
| admin | 승인·확인 요청과 대기함, 알림, 정합성 점검 결과·마감 차단 (2026-11-23 추가) | 확정 사항 #61·#84, 가이드 O1·O5 | admin | 2 |

> 💡 **정의서 대비 모듈을 더 나눈 부분:** 시리얼 장비(equipment), 배정(allocation), 금액(cost)은 v1.1에서 새로 생긴 영역이다. 각각 상태 규칙과 권한 규칙이 독립적이라 project나 inventory 안에 넣으면 두 모듈이 비대해진다. 배정은 보유 재고(inventory)와 예정 물량(delivery) 양쪽을 참조하므로 별도 모듈이 경계를 지키기 쉽다.

## 4. 모듈 내부 구조

모든 모듈은 같은 모양을 따른다. 모듈 안은 DDD 계층(web·application·domain·infrastructure)으로 나눈다. 근거: [ADR-19 모듈 내부 구조: DDD 계층](https://app.notion.com/p/429b82ca31e5816c85d0f02aeb53ddf8). 예시는 핵심 모듈인 `inventory`.

```txt
inventory/
├── package-info.java                    @ApplicationModule 선언, 허용 의존 명시
├── api/                                 ◀ 다른 모듈이 쓸 수 있는 유일한 영역 (@NamedInterface("api"))
│   ├── InventoryCommands.java           입고·출고·이동·조정·취소 요청 (인터페이스)
│   ├── StockQueries.java                보유 수량 조회 (인터페이스)
│   ├── dto/
│   │   ├── StockMovementRequest.java
│   │   └── StockSnapshot.java
│   └── event/
│       └── StockTransactionPosted.java
├── web/                                 REST 컨트롤러 (/api/v1/inventory/...). application과 api만 부른다
│   ├── StockTransactionController.java
│   ├── request/                         HTTP 요청 객체 (StockReceiptRequest …)
│   └── response/                        HTTP 응답 객체, View → 응답 MapStruct 매퍼
├── application/                         유스케이스. 트랜잭션 경계
│   ├── StockTransactionService.java     업무 동작 하나 = 메서드 하나, @Transactional. api.InventoryCommands 구현
│   ├── StockTransactionQueries.java     화면 조회 인터페이스 (구현은 infrastructure)
│   └── StockTransactionView.java        조회 결과 record
├── domain/                              업무 규칙. Spring Data·JDBC를 모른다
│   ├── StockTransaction.java            애그리거트 루트 (처리 묶음). JPA 매핑 포함
│   ├── LedgerEntry.java                 원장 라인 (LowData)
│   ├── TransactionType.java             초기재고·입고·출고·이동·조정·취소
│   ├── StockKey.java                    값 객체 (제품·위치·상태·소유)
│   ├── PostingPolicy.java               도메인 서비스: 미등록 제품·수량·재고 초과 검증
│   ├── StockTransactionRepository.java  저장소 인터페이스 (순수 Java)
│   └── CurrentStockLocks.java           재고 행 잠금 인터페이스
└── infrastructure/
    └── persistence/                     DB 접근 구현
        ├── JpaStockTransactionRepository.java   extends JpaRepository<StockTransaction, UUID>, StockTransactionRepository
        ├── JdbcCurrentStockLocks.java            잠금 SQL (재고 키 순서, FOR UPDATE)
        └── JdbcStockTransactionQueries.java      JdbcClient 조회 → View record
```

| 영역 | 역할 | 의존할 수 있는 곳 | 모듈 밖 접근 |
| --- | --- | --- | --- |
| `api/` | 다른 모듈이 부르는 인터페이스, DTO, 발행 이벤트, 위 모듈이 구현하는 확인 인터페이스(5절 규칙 7) | 자기 모듈의 `api` | 허용 |
| `web/` | HTTP 엔드포인트, 요청·응답 객체. 입력 형식 검사 뒤 application을 부른다. 로그인 세션·보안 필터 같은 HTTP 입구 설정은 `web/security/` | `application`, `api`, `domain`의 enum·값 객체(엔티티는 안 됨) | 프론트엔드만 |
| `application/` | 유스케이스 서비스(트랜잭션 경계, 권한·순서 조합), 화면 조회 인터페이스와 View record, `api` 인터페이스 구현 | `domain`, `api` | 금지 |
| `domain/` | 애그리거트(엔티티), 값 객체, 도메인 서비스, 저장소·잠금 인터페이스 | 자기 모듈의 `domain`, `common` | 금지 |
| `infrastructure/` | `domain`·`application` 인터페이스의 기술 구현. `persistence/`(JPA·JdbcClient), 그 밖에 파일 저장 등 밖으로 나가는 기술별 하위 패키지 | `domain`, `application` | 금지 |

- 하위 패키지는 `api`만 `@NamedInterface`로 공개한다. 나머지는 Spring Modulith가 모듈 밖 참조를 막는다(ModularityTest). 모듈 안 계층 간 규칙은 `LayerRulesTest`(ArchUnit)가 막는다(7절).
- **domain은 기술을 모른다.** 저장소는 domain에 순수 Java 인터페이스(`StockTransactionRepository`: `save`, `findById` 등 쓰는 메서드만)로 두고, Spring Data 인터페이스(`JpaStockTransactionRepository extends JpaRepository<…>, StockTransactionRepository`)는 `infrastructure/persistence`에 package-private으로 둔다. domain은 `org.springframework.data`·`org.springframework.jdbc`를 가져오지 않는다. JPA 매핑 애너테이션(`@Entity`, `@Version` 등)은 엔티티에 그대로 둔다. 별도 저장용 모델을 두지 않는다.
- **id를 앱이 정하는 엔티티**(통화 코드처럼)는 Spring Data의 `save`가 기존 행을 찾아 고치는 방식(merge)으로 동작해, 그사이 같은 id가 들어왔으면 덮어쓴다. 그래서 domain 저장소에 `insert`를 두고 `infrastructure/persistence`의 조각 구현(`…InsertsImpl`, `EntityManager.persist`)이 맡는다. 엔티티가 Spring Data의 `Persistable`을 구현하지 않기 위해서다. UUID v7을 생성하는 엔티티는 해당 없다.
- **도메인 서비스**는 여러 애그리거트에 걸친 규칙이나 저장소·잠금이 필요한 규칙(예: 마지막 관리자 보호)을 둔다. 필요한 DB 접근은 domain의 인터페이스로 받는다. 애그리거트 하나로 끝나는 규칙은 애그리거트 메서드에 둔다.
- **조회는 domain을 거치지 않는다.** application에 조회 인터페이스(`…Queries`)와 결과 record(`…View`)를 두고, `infrastructure/persistence`의 JdbcClient 구현이 필요한 열만 골라 View로 돌려준다. 컨트롤러는 `web/response`의 MapStruct 매퍼로 View를 응답으로 바꾼다(개발 컨벤션 3절). 등록·수정 API도 저장 뒤 같은 조회로 응답을 만든다.
- **SQL을 쓰는 곳은 세 군데뿐이다.** 모두 `infrastructure/persistence`에 있다.

  | 종류 | 인터페이스 | 구현 |
  | --- | --- | --- |
  | 화면 조회 | `application/…Queries` | `Jdbc…Queries` (JdbcClient) |
  | 엔티티 불러오기·저장 | `domain/…Repository` | `Jpa…Repository` (Spring Data가 만든다. SQL을 직접 쓰지 않는다) |
  | 잠금·확인처럼 저장소가 아닌 DB 접근 | `domain`의 해당 인터페이스 (`CurrentStockLocks`, `AdminRoster`) | `Jdbc…` (JdbcClient) |

  Repository에는 화면 조회 메서드를 두지 않는다. View를 돌려주려면 domain이 화면용 타입을 알아야 하고, 화면이 늘수록 Repository가 모든 SQL이 모이는 곳이 되기 때문이다.
- domain 파일이 많아지면 애그리거트별 하위 패키지(`domain/transaction`, `domain/stock`)로 나눈다. 계층 규칙은 같다.
- 엔티티는 모듈 밖으로 나가지 않는다. 다른 모듈에는 `api/dto`만 넘긴다.
- 컨트롤러 요청·응답 객체(`web/request`, `web/response`)와 모듈 간 DTO(`api/dto`)는 분리한다. 화면이 바뀌어도 모듈 간 계약은 그대로 유지하기 위해서다.
- 다른 모듈의 확인 인터페이스(5절 규칙 7)는 구현하는 모듈의 `application`에 구현체를 두고, DB 조회가 필요하면 그 모듈의 `…Queries`를 부른다.

## 5. 의존 규칙

```txt
importing ─┐
dashboard ─┤
cost ──────┼──▶ project ──▶ partner
delivery ──┤       │
allocation ┤       ▼
equipment ─┴──▶ inventory ──▶ warehouse
                    │
                    └──▶ product

dashboard ──▶ allocation (배정 가능 수량·프로젝트 활성 배정 합을 조회 SQL로만 읽는다)
모든 모듈 ──▶ common, user(권한 확인)
승인·확인 요청, 알림, 변경 이력을 쓰는 모듈 ──▶ admin (api만)
admin ──(ReviewDecided 이벤트)──▶ 대상 모듈이 승인·반려·거둠 결과를 처리
아래 모듈 ──(동기 이벤트 / 확인 인터페이스)──▶ 위 모듈이 받거나 구현 (규칙 6·7)
```

| 모듈 | 의존 가능 대상 |
| --- | --- |
| common | 없음 (공유 모듈. 다른 모듈에 의존하지 않는다) |
| user | common |
| product | admin(변경 이력 제공), user, common |
| partner | user, common |
| warehouse | partner(외부 위치의 상대 업체), user, common |
| inventory | product, warehouse, partner(소유 업체·상대 거래처), admin, user, common |
| equipment | product, warehouse, inventory, partner, project(기준일 전 납품 장비), admin, user, common |
| project | product, partner, inventory(월 마감 여부, api만), admin(변경 이력 제공), user, common |
| allocation | inventory, equipment, warehouse·partner(조회 표시), project, delivery, product, admin(배정 해제 알림), user, common |
| delivery | project, inventory, equipment(api), product, partner, user, common. allocation·loan은 모른다 (규칙 8) |
| loan | inventory, equipment, allocation, project, delivery(정산 방식 바꾸기의 납품 회차), partner, product, admin, user, common |
| cost | project, product, loan, inventory, delivery, equipment, allocation(마진·재고 평가액 계산), admin(금액 변경 이력), user, common |
| dashboard | project, inventory, product, warehouse(자사 창고 위치), allocation(배정 가능 수량·프로젝트 활성 배정 합), user, common (조회 SQL만) |
| importing | project(첨부 대상 문서 확인·label), user(열기 권한), admin(파일 없음 알림), common |
| admin | user, common. 다른 모듈은 admin의 api(요청·알림 만들기, 대상별 최근 요청 읽기, 변경 이력 인터페이스 구현)를 쓰고, 승인·반려 결과는 admin이 이벤트로 알려 대상 모듈이 처리한다(순환 의존 방지). 정합성 점검은 여러 스키마를 읽기 전용 SQL로 조회한다 (2026-11-23) |

2026-11-24: 표의 빈칸(common·user 행)과 그림·API 행에 있는데 표에 없던 의존을 채우고 규칙 5–8을 정했다. 이 표는 각 모듈의 `package-info.java`(`@ApplicationModule(allowedDependencies)`)와 같고 ModularityTest가 검사한다. 다른 모듈이 쓰는 공개 영역은 각 모듈의 `api`(`@NamedInterface("api")`)라서, 그 모듈의 `api`를 쓰면 package-info에 `"common :: api"`, `"product :: api"`처럼 적는다(모듈 이름만 적으면 `api`는 허용되지 않는다).

**핵심 규칙**

1. **원장을 쓰는 곳은 inventory 하나뿐이다.** delivery가 창고 경유 출고를 할 때도 `InventoryCommands`를 호출할 뿐 원장 테이블에 직접 쓰지 않는다.
2. **inventory는 업무 모듈(project·delivery·allocation)을 모른다.** 요청 출처는 `source_type`, `source_id`, `reference_no`로만 기록한다.
3. **직납은 재고를 움직이지 않는다.** delivery·equipment(`equipment/api/DirectDeliveries`)·거래 문서 처리 수량만 갱신한다. inventory는 업무 날짜·월 마감 확인(`inventory/api/BusinessDates`)만 부른다 (WH-08, INV-34).
4. **project의 매입·매출 수량은 재고를 바꾸지 않는다** (PO-04). 차이 수량 표시는 조회만 한다.
5. **삭제는 그 데이터를 가진 모듈 안에서 끝난다.** 삭제 표시는 각 테이블의 `deleted_at`·`deleted_by`이고, 여러 모듈을 모으는 삭제 목록·삭제 기록은 없다. 삭제는 되돌리지 않는다. 예외인 거래 문서·대차 문서 되살리기(PRJ-05)도 각각 project·loan이 한다. 되살리기가 입출고·배정·납품·정산을 다시 만들지 않는다 (NFR-05, INV-54)
6. **순환 의존 금지. 아래 모듈(의존을 받는 쪽, 먼저 만드는 단계)은 위 모듈을 모른다.** 같은 트랜잭션의 후속 처리는 아래 모듈이 동기 이벤트를 발행하고 위 모듈이 받는다(예: inventory의 `PeriodClosed`를 cost가 받아 월 마감 평가액을 저장). 리스너가 예외를 던지면 전체가 롤백된다.
7. **아래 모듈이 위 모듈의 답이 필요하면 확인 인터페이스를 쓴다.** 아래 모듈 `api/`에 인터페이스를 두고(예: product의 "이 제품을 쓰는 곳이 있나") 위 모듈이 구현한다. 아래 모듈은 구현 목록을 주입받아 모아 부른다. 목록 응답에 붙는 값(배정 수량, 금액, 첨부 수)은 id 여러 개를 한 번에 묻는다. 위 모듈만 아는 목록 조건(거래 문서의 "단가 빠진 문서만" = `project/api/TradeDocumentPriceGaps`, cost 구현)도 인터페이스로 묻는다. 조회 SQL(`…Queries` 구현)은 의존이 허용된 아래 모듈의 테이블을 JOIN해 필터·정렬·표시에 쓸 수 있다. 쓰기와 업무 검사(사용 여부 확인·잠금)는 그 모듈의 `api`로만 한다. 위 모듈 테이블을 읽는 SQL은 admin 정합성 점검에만 쓴다.
8. **업무 모듈끼리도 단계 순서를 지킨다.** 배정 검사와 창고 출고의 배정 소진은 inventory가 원장을 쓰며 자기 `api/StockAllocations`를 부르고 allocation이 구현한다(규칙 7). 그래야 API 명세서 1.10 순서(실사 잠금 → 배정 소진 → 재고 잠금)와 모든 재고 처리의 배정 검사(INV-36)를 한곳에서 지킨다. 예정 배정 전환(입고·검수 판정), 처리 취소 때 전환·소진 되돌림, 검수 대기 재고가 줄 때 넘친 검수 대기 배정 자동 해제(INV-81)도 inventory가 같은 인터페이스로 부른다. 입고 취소·정정과 검수가 inventory에 있고, 잠금 순서(배정 → 재고)와 정정·실사 조정의 미룬 검사를 한곳에서 지키기 위해서다. 거래 품목 잔량 마감 때 예정 배정 해제·수량 검사, 프로젝트 완료 검사는 project `api/TradeLineAllocations`를 allocation이 구현한다. 차입 직납은 delivery `api/DirectLoanLines`를 loan이 구현해 같은 트랜잭션에서 대차 품목을 확인하고 받은 수량을 올린다(빌려준 업체가 장비 소유가 되고 ③ 막기가 동기 검사라 이벤트로는 안 된다). 초기 재고의 대차 연결과 ③ 영구 출고 막기는 inventory `api/LoanStock`, 차입 상환 배정 대상 확인은 allocation `api/LoanRepayTargets`를 loan이 구현한다. 처리 이력의 출처 이름은 inventory `api/TransactionSourceLabels`를 project(거래 문서·프로젝트)·loan(대차 문서)이 구현한다. 정산 방식 바꾸기의 납품 회차는 loan이 delivery api를 불러 만든다. 2단계에 만든 delivery는 3단계 모듈이 들어와도 바뀌지 않는다 (2026-11-24).

**검증 테스트**

```java
class ModularityTest {
    ApplicationModules modules = ApplicationModules.of(AssetApplication.class);

    @Test
    void verifiesModularStructure() {
        modules.verify();   // 다른 모듈의 공개되지 않은 패키지 참조, 순환 의존, 허용되지 않은 의존 시 실패
    }

    @Test
    void writesDocumentation() {
        new Documenter(modules).writeDocumentation();   // 모듈 다이어그램 자동 생성
    }
}
```

## 6. 리소스와 DB 마이그레이션

```txt
resources/
├── application.yml            공통 설정
├── application-local.yml      로컬 (docker-compose PostgreSQL)
├── application-prod.yml       운영 (환경 변수로 접속 정보 주입)
└── db/migration/
    ├── V1__baseline_v1.sql          docs/db/ddl/asset_v1_create.sql (스키마 15개, 테이블 54개, 원장 차단 트리거, 초기 데이터)
    ├── V2__{모듈}_{설명}.sql
    └── ...
```

- 파일명: `V{순번}__{모듈}_{설명}.sql`. 순번은 main에 합치는 순서대로 1씩 올리고, 모듈은 설명 앞에 쓴다(예: `V2__project_add_xxx.sql`). 두 PR이 같은 순번을 쓰면 Flyway가 중복 버전으로 실패하므로 main을 합친 뒤 번호를 올린다. (2026-11-24 `V{대버전}_{모듈 번호}{순번}`에서 바꿈: 이미 적용된 큰 번호 뒤에 작은 모듈 번호를 더하면 Flyway가 순서 밖이라 거부한다)
- `V1`은 `asset_v1_create.sql`을 `BEGIN;`/`COMMIT;`만 빼고 그대로 옮긴 것이다(Flyway가 파일마다 트랜잭션을 건다). 스키마끼리 외래 키가 서로 물려 있어(원장 ↔ 장비 이력 등) 모듈별 파일로 나누지 않는다 (2026-11-24).
- 이미 main에 합친 마이그레이션은 고치지 않는다. 바꿀 것은 새 순번 파일로 넣는다. v2 제약(`asset_v2_constraints.sql`)도 서비스 테스트 뒤 새 순번으로 넣는다.
- 애플리케이션 DB 계정에는 `inventory.ledger_entries`의 UPDATE·DELETE 권한을 주지 않는다 (HIST-02, NFR-08).
- DB 접속 정보는 yml에 쓰지 않고 환경 변수로 넣는다 (NFR-01).

## 7. 테스트 구조

| 위치 | 종류 | 내용 |
| --- | --- | --- |
| `ModularityTest` | 구조 | 모듈 경계·의존 규칙 검증 |
| `LayerRulesTest` | 구조 | 모듈 안 계층 규칙 검증(ArchUnit, 4절): web은 infrastructure와 domain 엔티티를 쓰지 않는다, domain은 application·web·infrastructure와 Spring Data·JDBC를 모른다, application은 infrastructure를 모른다 |
| `{모듈}/domain/...Test` | 단위 | 애그리거트·값 객체·도메인 서비스의 검증 로직, 상태 전이, 계산 (DB 없이) |
| `{모듈}/...IntegrationTest` | 통합 | Testcontainers PostgreSQL로 트랜잭션·잠금 검증 |
| `{모듈}/web/...ApiTest` | API | 권한, 요청 검증, 응답 형식 |
| `acceptance/` | 검수 | 검수 시나리오 AT-01~21을 자동화한 테스트 |

동시성 검수(AT-06 마지막 재고 동시 출고, AT-10 장비 중복 출고)는 통합 테스트에서 여러 스레드로 같은 요청을 보내 한 건만 확정되는지 확인한다.

## 8. 네이밍 규칙

| 대상 | 규칙 | 예시 |
| --- | --- | --- |
| 패키지 | 소문자 단수 | `inventory`, `delivery` |
| 모듈 공개 인터페이스 (`api`) | `{도메인}Commands` / `{도메인}Queries` | `InventoryCommands`, `StockQueries` |
| 유스케이스 서비스 (`application`) | `{애그리거트}Service` | `StockTransactionService`, `UserService` |
| 화면 조회 인터페이스·결과 (`application`) | `{애그리거트}Queries` / `{대상}View` | `UserQueries`, `UserView` |
| 저장소 인터페이스 (`domain`) | `{애그리거트}Repository` | `StockTransactionRepository` |
| 그 밖의 DB 접근 인터페이스 (`domain`) | 하는 일을 나타내는 이름 | `CurrentStockLocks`, `AdminRoster` |
| 기술 구현 (`infrastructure`) | 기술 접두 + 인터페이스 이름 | `JpaStockTransactionRepository`, `JdbcUserQueries`, `JdbcCurrentStockLocks` |
| 컨트롤러 | `{리소스}Controller` | `StockTransactionController` |
| 응답 매퍼 (`web/response`) | `{리소스}ResponseMapper` | `StockTransactionResponseMapper` |
| 이벤트 | 과거형 | `StockTransactionPosted`, `TradeDocumentDeleted` |
| API 경로 | `/api/v1/{모듈}/{리소스}` 단수형(2026-11-23 복수형에서 변경), kebab-case. 모듈의 대표 리소스는 모듈 경로 자체 | `/api/v1/inventory/stock-transaction`, `/api/v1/product/{id}` |
| DB 테이블 | snake_case 복수형, 모듈 스키마 접두 | `inventory.ledger_entries` |

## 9. 새 모듈 추가 절차

1. `kr.co.unipoint.asset.{모듈}` 아래 `package-info.java`와 필요한 계층 패키지(`api/`, `web/`, `application/`, `domain/`, `infrastructure/persistence/`)를 만든다(4절). 쓰지 않는 계층은 만들지 않는다.
2. `package-info.java`에 허용 의존 모듈을 선언한다. `api/`에는 `package-info.java`로 `@NamedInterface("api")`를 붙인다.
3. 새 순번의 Flyway 마이그레이션으로 스키마·테이블을 만든다(6절).
4. 이 문서의 모듈 목록과 의존 규칙 표를 갱신한다.
5. `ModularityTest`와 `LayerRulesTest`가 통과하는지 확인한다.
