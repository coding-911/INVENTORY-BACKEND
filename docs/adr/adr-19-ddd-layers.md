# ADR-19 모듈 내부 구조: DDD 계층 (web·application·domain·infrastructure)

> 원본(노션): https://app.notion.com/p/429b82ca31e5816c85d0f02aeb53ddf8  
> **노션이 원본이다.** 이 파일과 노션이 다르면 노션을 따른다.  
> 상태: 채택. 영역: 아키텍처, 백엔드. ADR-2 "Spring Boot + 모듈형 모놀리스 채택"의 모듈 하나 안을 어떻게 나누는지 정한다. 구조 그림과 이름 규칙은 `dev/directory-structure.md` 4·7·8절.

## 1. 배경

첫 API(user·cost)를 만들면서 모듈 안은 `internal/` 한 패키지에 엔티티·DB 접근·서비스를 함께 두었다. 기능이 늘면 한 패키지에 파일이 쌓이고, 무엇이 업무 규칙이고 무엇이 DB 기술인지 나뉘지 않는다. 문서에 있던 `internal/{domain,repository,service}`도 저장소가 Spring Data 인터페이스라 업무 규칙이 DB 기술에 묶인다. 그래서 DDD 계층으로 나누고, 저장소도 도메인과 섞이지 않게 하기로 했다.

## 2. 결정

| 항목 | 결정 |
|---|---|
| 모듈 안 패키지 | `api/`(다른 모듈 공개, `@NamedInterface("api")`), `web/`(컨트롤러·요청·응답, 로그인 세션·보안 필터), `application/`(유스케이스 서비스·트랜잭션, 조회 인터페이스·View), `domain/`(애그리거트·값 객체·도메인 서비스·저장소 인터페이스), `infrastructure/`(`persistence/` 등 기술 구현). `internal/` 단계는 두지 않는다 |
| 의존 방향 | web → application → domain ← infrastructure. web은 domain의 enum·값 객체만 쓰고 엔티티는 쓰지 않는다. application은 infrastructure를 모른다 |
| 저장소 | domain에 순수 Java 인터페이스(`XRepository`: 쓰는 메서드만). Spring Data 인터페이스 `JpaXRepository extends JpaRepository<X, UUID>, XRepository`는 `infrastructure/persistence`에 package-private으로. domain은 `org.springframework.data`·`org.springframework.jdbc`를 가져오지 않는다 |
| JPA 매핑 | 엔티티(domain)에 애너테이션을 직접 붙인다. 별도 저장용 모델은 두지 않는다 |
| 조회 | domain을 거치지 않는다. application의 `XQueries` 인터페이스를 infrastructure의 JdbcClient 구현이 채워 View record로 돌려준다. JPA Specification은 쓰지 않는다 |
| 변환 | View → 응답·모듈 간 DTO는 MapStruct(매퍼는 `web/response`, `api/dto`용은 `application`). 요청 → 엔티티, 엔티티 → DTO에는 쓰지 않는다 |
| 규칙 강제 | 모듈 사이는 ModularityTest, 모듈 안 계층은 `LayerRulesTest`(ArchUnit). 엔티티 업무 메서드는 public이고 테스트가 web에서 못 쓰게 막는다 |

## 3. 결정별 후보와 이유

### 3.1 계층 나누기

| 후보 | 결과 |
|---|---|
| `internal/` 한 패키지 (첫 API 코드) | 버림. 기능이 늘면 파일이 한곳에 쌓이고 업무 규칙과 DB 기술이 섞인다 |
| `internal/{domain,repository,service}` (이전 문서) | 버림. 저장소가 Spring Data 인터페이스라 업무 규칙이 기술에 묶이고, `internal` 한 단계가 더 깊다 |
| **`api`·`web`·`application`·`domain`·`infrastructure`** | **채택** |

- Spring Modulith는 모듈 최상위 패키지 밖의 하위 패키지를 모두 비공개로 본다. `api`만 `@NamedInterface`로 열면 되므로 `internal`이 따로 필요 없다.
- 업무 규칙(domain)이 DB 없이 단위 테스트되고, 유스케이스(application)마다 트랜잭션 경계가 한곳에 모인다.

### 3.2 저장소 위치

| 후보 | 결과 |
|---|---|
| domain에 `JpaRepository`를 상속한 인터페이스 | 버림. domain이 Spring Data에 묶이고, `findAll`·`deleteAll` 등 쓰지 않는 메서드까지 모두 열린다. 단위 테스트의 가짜 구현도 만들기 어렵다 |
| **domain에 순수 인터페이스, infrastructure에 Spring Data 구현** | **채택** |

- 비용: 애그리거트마다 인터페이스가 두 개다. Spring Data 인터페이스가 domain 인터페이스를 함께 상속하므로 구현 코드는 따로 쓰지 않는다.
- 잠금 SQL처럼 저장소가 아닌 DB 접근도 domain에 인터페이스(예: `AdminRoster`, `CurrentStockLocks`)를 두고 infrastructure에서 구현한다.
- 보안 필터·로그인 세션 시작은 HTTP 요청을 받는 입구라 `web/security`에 둔다. infrastructure는 DB·파일처럼 밖으로 나가는 기술만 둔다. 컨트롤러가 로그인 세션을 시작해야 하는데 web은 infrastructure를 쓸 수 없기 때문이기도 하다.

### 3.3 JPA 매핑 위치

| 후보 | 결과 |
|---|---|
| domain 모델과 JPA 저장 모델을 따로 두고 변환 | 버림. 엔티티마다 클래스와 변환 코드가 두 배가 된다. DB를 바꿀 계획이 없는 사내 앱에서 얻는 것이 작다 |
| **엔티티에 JPA 애너테이션 직접** | **채택** |

- domain이 `jakarta.persistence` 애너테이션은 가진다. 이것은 매핑 정보일 뿐 실행 코드가 아니라서 받아들인다. Spring Data·JDBC 호출은 domain에 두지 않는다.

### 3.4 조회와 변환

집계(재고 합계·마진·정합성 점검)는 어느 쪽이든 SQL이라 비교에서 뺀다. 비교 대상은 모듈 안의 화면 조회(목록·상세·검색)다.

| 기준 | JPA Specification | JdbcClient |
|---|---|---|
| 조건 조합 | 조건을 메서드로 만들어 재사용(유리) | 들어온 조건만 붙이는 코드를 직접 쓴다 |
| 소프트 삭제 | `@SQLRestriction`이 자동 적용(유리) | 쿼리마다 직접 쓴다. 빠뜨리면 삭제된 행이 나온다 |
| 페이지 개수 쿼리 | 자동(유리) | 직접 쓴다 |
| 열 이름 검사 | 메타모델을 쓰면 컴파일 시점(어노테이션 프로세서 추가) | 실행 시점(테스트) |
| 읽는 열 | 엔티티 전체, 영속성 컨텍스트에 올림 | 화면에 필요한 열만(유리) |
| 쿼리 수 | 응답으로 바꿀 때 지연 로딩(N+1) 위험, fetch join은 페이지 개수 쿼리와 충돌 | 화면 하나에 쿼리 하나(유리) |
| PostgreSQL 기능·튜닝 | `ILIKE`·윈도 함수·CTE가 어렵다. 실행 SQL을 로그에서 찾아야 한다 | 그대로 쓰고 바로 `EXPLAIN ANALYZE`(유리) |
| 조회 방식 수 | 계산 값이 붙는 화면은 SQL이라 둘 | 하나(유리) |

| 후보 | 결과 |
|---|---|
| 엔티티를 불러와 응답 DTO로 변환 | 버림. 화면에 필요 없는 열과 연관까지 읽고, 목록에서 쿼리가 줄줄이 나가기(N+1) 쉽다 |
| JPA Specification (기준 정보 목록만, 나머지는 SQL) | 버림. 아래 이유 |
| jOOQ (타입 안전 SQL) | 보류. 아래 다시 따질 조건 |
| **application의 조회 인터페이스 + JdbcClient 구현 → View record** | **채택** |

- **Specification을 쓰지 않는 이유:** Specification이 나은 곳은 계산 값 없는 단순 목록(제품·거래처·창고·계정)뿐이다. 2단계부터의 재고 현황·원장 이력·거래 문서·배정·납품·대차 목록은 한 줄마다 잔량·배정 수량·합계가 붙어 SQL이 필요하다. 단계가 진행될수록 Specification이 맡을 곳은 줄고 조회 방식만 둘로 나뉜다. 원장처럼 계속 쌓이는 테이블은 인덱스·키셋 페이지 조회 같은 SQL 튜닝이 필요해지고, 코드를 사람이 검토하므로 쓴 SQL을 그대로 읽고 `EXPLAIN`할 수 있는 쪽이 낫다.
- **다른 모듈 데이터는 두 방식 모두 같은 규칙이다.** 조회 SQL은 의존이 허용된 아래 모듈의 테이블을 JOIN해 필터·정렬·표시에 쓸 수 있고, 쓰기와 업무 검사는 그 모듈의 api로만 한다(디렉토리 구조 5절 규칙 7). 근거: 필터·정렬·페이지를 SQL 한 번에 처리해야 목록을 품번순 등으로 정확히 자를 수 있다. id를 받아 거르는 방식은 다른 모듈 값으로 정렬할 수 없고, 값을 복사해 두면 맞추는 일이 생긴다. 테이블이 바뀌면 위 모듈 조회 SQL도 고쳐야 하지만, 조회 테스트가 빌드에서 잡는다. 그래서 이것은 두 방식의 차이가 아니다.
- **JdbcClient의 약점은 이렇게 막는다:** 소프트 삭제 테이블을 읽는 Queries 구현마다 "삭제된 행은 나오지 않는다" 테스트를 둔다. common의 조건 조립 도구 하나로 조건 붙이기·바인딩·정렬 허용 목록·개수 쿼리를 처리한다(첫 목록 API 때 만든다). 모든 Queries 구현을 Testcontainers PostgreSQL로 실행해 열 이름 오타를 잡는다(개발 컨벤션 5절).
- **이 결정은 되돌리기 쉽다.** 조회 기술은 application의 `…Queries` 인터페이스 뒤 `infrastructure/persistence` 구현에만 있다. 바꿀 때는 Queries 구현 클래스 하나씩, 서비스·컨트롤러·도메인을 건드리지 않고 바꾼다.
- **jOOQ를 다시 따질 조건:** 컴파일 시점 열 검사와 조건 조합을 함께 주지만, 그 이득 대부분은 "모든 Queries 구현을 실제 DB로 테스트"가 이미 가져간다. 새 라이브러리와 빌드 때 스키마 코드 생성 단계가 드는 비용이 더 크다. 다음 중 하나가 생기면 다시 따진다: 열 이름 변경·오타가 테스트를 빠져나가 검토나 운영에서 발견된다 / 조건 조립 도구로 감당하기 어려운 동적 검색 화면(조건 조합이 많고 하위 쿼리가 붙는 화면)이 여럿 생긴다 / 보고서·집계 화면이 늘어 SQL 문자열 관리가 실제 부담이 된다. 무료판의 PostgreSQL 18 지원 여부는 그때 확인한다.
- 쓰기는 애그리거트 메서드로만 값을 바꾸고(자동 복사 금지), 응답은 저장 뒤 같은 조회로 만든다.

| 변환 후보 (View → 응답) | 결과 |
|---|---|
| 응답 record의 `from(view)`를 손으로 | 버림. record 생성자는 순서로 넣으므로 같은 타입 필드(`itemCode`·`name` 등)를 바꿔 넣어도 컴파일된다. 금액 있는·없는 응답(INV-83)까지 모듈마다 비슷한 코드가 반복된다 |
| View를 응답으로 그대로 돌려주기 | 버림. 화면이 바뀔 때 application이 같이 바뀌어 계층을 나눈 의미가 줄어든다 |
| **MapStruct (View → 응답·`api/dto`만)** | **채택** |

- MapStruct는 이름으로 맞추고 `unmappedTargetPolicy = ERROR`로 빠진 필드를 빌드에서 잡는다. 컴파일할 때 코드를 만들어 실행 중 리플렉션이 없다.
- 요청 → 엔티티에는 쓰지 않는다(검증·변경 이력을 건너뛰는 자동 복사 금지). 조회가 엔티티를 거치지 않으므로 엔티티 → DTO에도 쓰지 않는다. 매퍼 안에 계산·권한 판단을 넣지 않는다.

### 3.5 규칙 강제

- 계층 규칙은 사람이 리뷰에서 놓치기 쉬워 `LayerRulesTest`(ArchUnit)로 빌드에서 막는다. ArchUnit은 Spring Modulith 테스트에 이미 들어 있어 새 라이브러리가 아니다.
- 엔티티 업무 메서드를 package-private으로 숨기면 application 서비스가 다른 패키지라 부를 수 없다. 그래서 public으로 두고, web이 엔티티를 쓰지 못하게 테스트로 막는다.

## 4. 영향

- 디렉토리 구조 2·4·7·8·9절, 개발 컨벤션 3·4·5·6·9절, 백엔드 기술 스택(MapStruct 사용 범위, 쓰지 않는 것에 Specification·jOOQ 보류), ADR-16(변환·복잡한 조회 행), 불변 조건 목록 INV-13 강제 위치
- 코드: 이미 만든 user·cost·common 모듈을 새 구조로 옮기고 `LayerRulesTest`를 더한다. 동작은 바꾸지 않는다(구조만 옮기는 PR 하나)

## 5. 남은 일

없음
