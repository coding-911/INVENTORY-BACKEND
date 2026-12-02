package kr.co.unipoint.asset.user.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import kr.co.unipoint.asset.user.domain.Permission;

/**
 * 역할 수정 요청 (API 목록 "역할 수정"). 바꿀 항목만 보낸다. 코드는 바꿀 수 없다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param name 보내면 비어 있으면 안 된다
 * @param description 빈 문자열이면 비운다 (API 명세서 1.9)
 * @param permissions 주면 통째로 바꾼다. 빈 배열이면 권한을 모두 뺀다
 */
public record RoleUpdateRequest(
        @NotNull Integer version,

        @Size(max = 50) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String name,

        @Size(max = 200) String description,
        List<@NotNull Permission> permissions) {}
