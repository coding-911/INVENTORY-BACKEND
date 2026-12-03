package kr.co.unipoint.asset.partner.application;

import java.util.List;
import kr.co.unipoint.asset.partner.domain.PartnerRole;

/**
 * 거래처 목록 검색 조건 (API 목록 "거래처 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param keyword 거래처명·사업자등록번호에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param roles 구분 중 하나라도 가진 거래처. 비었으면 구분을 보지 않는다
 * @param active 사용 여부. null이면 둘 다
 */
public record PartnerFilter(String keyword, List<PartnerRole> roles, Boolean active) {

    public PartnerFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        roles = roles == null ? List.of() : List.copyOf(roles);
    }
}
