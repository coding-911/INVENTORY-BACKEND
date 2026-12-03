package kr.co.unipoint.asset.partner.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Set;
import kr.co.unipoint.asset.partner.domain.PartnerRole;

/**
 * 거래처 수정 요청 (API 목록 "거래처 수정"). 바꿀 항목만 보낸다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). 담당자는 담당자 API로 바꾼다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param businessRegNo 숫자 10자리, 하이픈은 있어도 된다(숫자만 저장). 빈 문자열이면 비운다
 * @param roles 보내면 통째로 바뀐다. 빈 배열이면 구분 없음
 * @param isActive false면 새 프로젝트·거래 문서·대차 문서·외부 위치에서 고를 수 없다. 지난 기록에는 그대로 남는다
 */
public record PartnerUpdateRequest(
        @NotNull Integer version,

        @Size(max = 200) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String partnerName,

        @Pattern(regexp = "\\s*|\\s*\\d{3}-?\\d{2}-?\\d{5}\\s*", message = "숫자 10자리(하이픈은 있어도 된다)여야 합니다")
        String businessRegNo,

        @Size(max = 300) String address,
        @Size(max = 50) String phone,
        Set<PartnerRole> roles,
        Boolean isActive,
        String note) {}
