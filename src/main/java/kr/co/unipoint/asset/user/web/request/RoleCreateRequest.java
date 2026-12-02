package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import kr.co.unipoint.asset.user.domain.Permission;

/**
 * 역할 만들기 요청 (API 목록 "역할 만들기").
 *
 * @param code 대문자로 시작하고 대문자·숫자·밑줄만, 30자 이하({@code ck_roles_code}). 만든 뒤 바꿀 수 없다
 * @param name 50자 이하
 * @param description 200자 이하. 빈 문자열이면 값 없음으로 저장한다(API 명세서 1.9)
 * @param permissions 권한 코드. 없거나 빈 배열이면 권한 없는 역할. 없는 코드면 400 {@code VALIDATION_FAILED}
 */
public record RoleCreateRequest(
        @NotNull @Size(max = 30) @Pattern(regexp = "[A-Z][A-Z0-9_]*", message = "대문자로 시작하고 대문자·숫자·밑줄만 넣어 주세요")
        String code,

        @NotBlank @Size(max = 50) String name,
        @Size(max = 200) String description,
        List<@NotNull Permission> permissions) {}
