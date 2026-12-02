package kr.co.unipoint.asset.user.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 응답 객체 {@code User} (API 명세서 3절).
 *
 * @param role 계정의 역할 하나
 * @param mustChangePassword 본인이 비밀번호를 바꿔야 하는 상태 (API 명세서 1.14)
 * @param lastLoginAt 로그인한 적이 없으면 null
 * @param updatedAt 고친 적이 없으면 null
 */
public record UserResponse(
        UUID id,
        String loginId,
        String name,
        String email,
        boolean isActive,
        MeResponse.Role role,
        boolean mustChangePassword,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {}
