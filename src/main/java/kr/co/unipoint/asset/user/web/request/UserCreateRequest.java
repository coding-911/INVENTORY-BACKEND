package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.EmailFormat;

/**
 * 계정 만들기 요청 (API 목록 "계정 만들기").
 *
 * @param loginId 삭제된 계정을 빼고 겹칠 수 없다
 * @param email {@link EmailFormat} 형식. 빈 문자열이면 값 없음 (API 명세서 1.9)
 * @param password 처음 쓸 비밀번호. 규칙은 없고 빈 값만 막는다(#100). 해시로만 저장한다
 * @param roleId 역할 하나. 없거나 삭제된 역할이면 400 {@code VALIDATION_FAILED}
 */
public record UserCreateRequest(
        @NotBlank @Size(max = 50) String loginId,
        @NotBlank @Size(max = 100) String name,

        @Size(max = 200) @Pattern(regexp = EmailFormat.REGEX, message = EmailFormat.MESSAGE)
        String email,

        @NotBlank @PasswordMaxBytes String password,
        @NotNull UUID roleId) {}
