package kr.co.unipoint.asset.user.application;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.user.domain.RoleRef;

/**
 * 계정 한 건 (응답 객체 {@code User}, API 명세서 3절).
 *
 * @param mustChangePassword 만들었거나 비밀번호를 초기화한 뒤 본인이 아직 바꾸지 않았으면 true (API 명세서 1.14)
 * @param lastLoginAt 로그인한 적이 없으면 null
 * @param updatedAt 고친 적이 없으면 null
 */
public record UserView(
        UUID id,
        String loginId,
        String name,
        String email,
        boolean active,
        boolean mustChangePassword,
        RoleRef role,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {}
