package kr.co.unipoint.asset.partner.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 담당자 추가 요청 (API 목록 "담당자 추가"). 거래처 등록의 {@code contacts}에도 쓴다. 선택 항목의 빈 문자열은 값 없음 (API 명세서 1.9).
 *
 * @param email {@code 아이디@도메인.끝}: {@code @}가 하나, 그 뒤에 {@code .}가 있고 그 사이와 양끝이 비어 있지 않아야 한다
 * @param isPrimary 없으면 false. true면 같은 거래처의 기존 주 담당자는 풀린다
 */
public record ContactCreateRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 100) String department,
        @Size(max = 100) String position,
        @Size(max = 50) String phone,

        @Size(max = 200)
        @Pattern(regexp = "\\s*|[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+", message = "이메일 형식(아이디@도메인.끝)이 아닙니다")
        String email,

        Boolean isPrimary) {}
