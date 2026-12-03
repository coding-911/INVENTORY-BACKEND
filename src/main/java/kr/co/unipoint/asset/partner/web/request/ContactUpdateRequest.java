package kr.co.unipoint.asset.partner.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kr.co.unipoint.asset.common.api.EmailFormat;

/**
 * 담당자 수정 요청 (API 목록 "담당자 수정"). 바꿀 항목만 보낸다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9).
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param isPrimary true로 바꾸면 같은 거래처의 기존 주 담당자는 풀린다
 */
public record ContactUpdateRequest(
        @NotNull Integer version,

        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String name,

        @Size(max = 100) String department,
        @Size(max = 100) String position,
        @Size(max = 50) String phone,

        @Size(max = 200) @Pattern(regexp = EmailFormat.REGEX, message = EmailFormat.MESSAGE)
        String email,

        Boolean isPrimary) {}
