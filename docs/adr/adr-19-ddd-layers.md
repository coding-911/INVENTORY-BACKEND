# ADR-19 모듈 내부 구조: DDD 계층 (web·application·domain·infrastructure)

> 원본(노션): https://app.notion.com/p/429b82ca31e5816c85d0f02aeb53ddf8  
> **노션이 원본이다.** 이 파일과 노션이 다르면 노션을 따른다.  
> 상태: 채택. 영역: 아키텍처, 백엔드. ADR-2 "Spring Boot + 모듈형 모놀리스 채택"의 모듈 하나 안을 어떻게 나누는지 정한다. 구조 그림과 이름 규칙은 `dev/directory-structure.md` 4·7·8절.

## 1. 배경

첫 API(user·cost)를 만들면서 모듈 안은 `internal/` 한 패키지에 엔티티·DB 접근·서비스를 함께 두었다. 기능이 늘면 한 패키지에 파일이 쌓이고, 무엇이 업무 규칙이고 무엇이 DB 기술인지 나뉘지 않는다. 문서에 있던 `internal/{domain,repository,service}`도 저장소가 Spring Data 인터페이스라 업무 규칙이 DB 기술에 묶인다. 그래서 DDD 계층으로 나누고, 저장소도 도메인과 섞이지 않게 하기로 했다.

## 2. 결정

| 항목 | 결정 |
|---|---|
| 모듈 안 패키지 | `api/`(다른 모듈 공개, `@NamedInterface("api")`), `web/`(컨트롤러·요청·응답), `application/`(유스케이스 서비스·트랜잭션, 조회 인터페이스·View), `domain/`(애그리거트·값 객체·도메인 서비스·저장소 인터페이스), `infrastructure/`(`persistence/` 등 기술 구현). `internal/` 단계는 두지 않는다 |
| 의존 방향 | web → application → domain ← infrastructure. web은 domain의 enum·값 객체만 쓰고 엔티티는 쓰지 않는다. application은 infrastructure를 모른다 |
| 저장소 | domain에 순수 Java 인터페이스(`XRepository`: 쓰는 메서드만). Spring Data 인터페이스 `JpaXRepository extends JpaRepository<X, UUID>, XRepository`는 `infrastructure/persistence`에 package-private으로. domain은 `org.springframework.data`·`org.springframework.jdbc`를 가져오지 않는다 |
| JPA 매핑 | 엔티티(domain)에 애너테이션을 직접 붙인다. 별도 저장용 모델은 두지 않는다 |
| 조회 | domain을 거치지 않는다. application의 `XQueries` 인터페이스를 infrastructure의 JdbcClient 구현이 채워 View record로 돌려주고, 응답은 `XResponse.from(view)` |
| 변환 라이브러리 | 쓰지 않는다(MapStruct 제외). JPA Specification도 쓰지 않는다 |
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

### 3.3 JPA 매핑 위치

| 후보 | 결과 |
|---|---|
| domain 모델과 JPA 저장 모델을 따로 두고 변환 | 버림. 엔티티마다 클래스와 변환 코드가 두 배가 된다. DB를 바꿀 계획이 없는 사내 앱에서 얻는 것이 작다 |
| **엔티티에 JPA 애너테이션 직접** | **채택** |

- domain이 `jakarta.persistence` 애너테이션은 가진다. 이것은 매핑 정보일 뿐 실행 코드가 아니라서 받아들인다. Spring Data·JDBC 호출은 domain에 두지 않는다.

### 3.4 조회와 변환

| 후보 | 결과 |
|---|---|
| 엔티티를 불러와 MapStruct로 응답 DTO 변환 | 버림. 화면에 필요 없는 열과 연관까지 읽고, 목록에서 쿼리가 줄줄이 나가기(N+1) 쉽다 |
| JPA Specification으로 검색 조건 조합 | 버림. Spring Data 타입이라 domain 저장소 인터페이스에 둘 수 없다 |
| **application의 조회 인터페이스 + JdbcClient 구현 → View record → `from(view)`** | **채택** |

- 쓰기는 애그리거트 메서드로만 값을 바꾸고(자동 복사 금지), 응답은 저장 뒤 같은 조회로 만든다. 그래서 엔티티 → DTO 자동 변환이 필요한 곳이 없어 MapStruct를 쓰지 않는다.
- 조회 SQL은 필요한 열만 고르고 값은 항상 바인딩한다.

### 3.5 규칙 강제

- 계층 규칙은 사람이 리뷰에서 놓치기 쉬워 `LayerRulesTest`(ArchUnit)로 빌드에서 막는다. ArchUnit은 Spring Modulith 테스트에 이미 들어 있어 새 라이브러리가 아니다.
- 엔티티 업무 메서드를 package-private으로 숨기면 application 서비스가 다른 패키지라 부를 수 없다. 그래서 public으로 두고, web이 엔티티를 쓰지 못하게 테스트로 막는다.

## 4. 영향

- 디렉토리 구조 2·4·7·8·9절, 개발 컨벤션 3·4·5·6·9절, 백엔드 기술 스택(MapStruct·Specification을 쓰지 않는 것으로), 불변 조건 목록 INV-13 강제 위치
- 코드: 이미 만든 user·cost·common 모듈을 새 구조로 옮기고 `LayerRulesTest`를 더한다. 동작은 바꾸지 않는다(구조만 옮기는 PR 하나)

## 5. 남은 일

- user·cost·common을 새 구조로 옮기는 PR과 `LayerRulesTest`
- 다른 모듈이 쓰는 로그인 사용자(`LoginUser`)를 `user/api`로 옮기기
