package kr.co.unipoint.asset.partner.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import kr.co.unipoint.asset.partner.domain.PartnerRole;

/**
 * 거래처 등록 요청 (API 목록 "거래처 등록"). 선택 항목의 빈 문자열은 값 없음 (API 명세서 1.9).
 *
 * @param businessRegNo 숫자 10자리. {@code 123-45-67890}처럼 하이픈이 있어도 되고, 숫자만 저장한다. 삭제된 거래처와도 겹칠 수 없다
 * @param roles 0~2개. 수리처·차입처처럼 둘 다 아닌 곳은 비워 둔다
 * @param contacts 담당자. 주 담당자는 한 명까지
 */
public record PartnerCreateRequest(
        @NotBlank @Size(max = 200) String partnerName,

        @Pattern(regexp = "\\s*|\\s*\\d{3}-?\\d{2}-?\\d{5}\\s*", message = "숫자 10자리(하이픈은 있어도 된다)여야 합니다")
        String businessRegNo,

        @Size(max = 300) String address,
        @Size(max = 50) String phone,
        Set<PartnerRole> roles,
        String note,
        List<@Valid ContactCreateRequest> contacts) {}
