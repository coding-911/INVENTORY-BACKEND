package kr.co.unipoint.asset.user.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 로그인에 필요한 {@code auth} 스키마 읽기·쓰기 (docs/db/table-definition.md 3절). 삭제된 사용자는 없는 것으로 본다. 구현은 {@code
 * infrastructure/persistence}.
 *
 * <p>로그인 시각과 비밀번호 변경은 DB 시각({@code now()})으로 기록하고, 비밀번호 변경은 읽은 해시와 같을 때만 바꾼다. 그래서 엔티티 저장이 아니라 SQL로
 * 한다. 계정의 권한은 그 역할의 권한이다(확정 사항 #106). 역할이 삭제돼도 그 역할인 계정은 없으므로(R4) 역할의 삭제 여부는 보지 않는다.
 */
public interface LoginAccounts {

    Optional<LoginAccount> findByLoginId(String loginId);

    /** 로그인할 때와 요청마다 세션을 확인할 때 쓴다. 기본 키(users·roles·role_permissions)로 읽는다. */
    Optional<LoginAccount> findById(UUID id);

    /** 마지막 로그인 시각을 DB 시각으로 남기고 그 시각을 돌려준다. {@code tokens_valid_after}와 같은 시계로 비교하기 위해서다. */
    Instant recordLogin(UUID id);

    /**
     * 본인 비밀번호 변경. 비밀번호 변경 필요 상태를 풀고 {@code tokens_valid_after}를 지금으로 기록해 그 전 세션을 모두 끊는다 (INV-80). 읽은 뒤
     * 다른 요청이 비밀번호를 먼저 바꿨으면 바꾸지 않고 false다(읽은 해시와 같을 때만 바꾼다).
     */
    boolean changePassword(UUID id, String currentHash, String newHash);

    boolean hasActiveAdmin();

    boolean loginIdExists(String loginId);

    /** 첫 관리자. 만든 사람이 없으므로 {@code created_by}는 자기 ID다. 처음 로그인하면 비밀번호를 바꿔야 한다. */
    UUID createFirstAdmin(String loginId, String name, String passwordHash);
}
