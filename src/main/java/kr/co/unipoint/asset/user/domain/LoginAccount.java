package kr.co.unipoint.asset.user.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 로그인과 세션 확인에 쓰는 계정 한 건 ({@link LoginAccounts}가 읽는다).
 *
 * @param tokensValidAfter 이보다 먼저 로그인한 세션은 끊는다 (INV-80). 없으면 null
 * @param permissions 역할의 권한 코드, 권한 목록 순서
 */
public record LoginAccount(
        UUID id,
        String loginId,
        String name,
        String passwordHash,
        boolean active,
        boolean mustChangePassword,
        Instant tokensValidAfter,
        RoleRef role,
        List<String> permissions) {

    /** 사용 중이고, 로그인한 뒤 권한·비밀번호 등이 바뀌지 않았으면 그 세션을 계속 쓸 수 있다. */
    public boolean allowsSessionFrom(Instant loginAt) {
        return active && (tokensValidAfter == null || !loginAt.isBefore(tokensValidAfter));
    }
}
