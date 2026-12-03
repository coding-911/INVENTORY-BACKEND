package kr.co.unipoint.asset.warehouse.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.LocationType;

/**
 * 위치 목록 검색 조건 (API 목록 "위치 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param keyword 위치 코드·이름에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param types 유형 중 하나. 비었으면 유형을 보지 않는다
 * @param active 사용 여부. null이면 둘 다
 */
public record LocationFilter(
        UUID warehouseId, List<LocationType> types, UUID partnerId, String keyword, Boolean active) {

    public LocationFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        types = types == null ? List.of() : List.copyOf(types);
    }
}
