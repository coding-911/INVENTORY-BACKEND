package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 계정 수정 요청 (API 목록 "계정 수정"). 바꿀 항목만 보낸다. 비밀번호는 비밀번호 초기화로 바꾼다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param loginId 보내면 비어 있으면 안 된다. 삭제된 계정을 빼고 겹칠 수 없다. 바꾸면 그 사람은 로그아웃된다
 * @param name 보내면 비어 있으면 안 된다
 * @param email 빈 문자열이면 비운다 (API 명세서 1.9)
 * @param roleId 없거나 삭제된 역할이면 400 {@code VALIDATION_FAILED}. 바꾸면 그 사람은 로그아웃된다
 * @param isActive 바꾸면 그 사람은 로그아웃된다
 */
public record UserUpdateRequest(
        @NotNull Integer version,

        @Size(max = 50) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String loginId,

        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String name,

        @Size(max = 200) String email,
        UUID roleId,
        Boolean isActive) {}
