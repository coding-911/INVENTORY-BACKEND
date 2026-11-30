package kr.co.unipoint.asset.user.web.response;

import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.user.internal.UserService.UserView;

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
        int version) {

    public static UserResponse from(UserView user) {
        return new UserResponse(
                user.id(),
                user.loginId(),
                user.name(),
                user.email(),
                user.active(),
                MeResponse.Role.from(user.role()),
                user.mustChangePassword(),
                user.lastLoginAt(),
                user.createdAt(),
                user.updatedAt(),
                user.version());
    }
}
