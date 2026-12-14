package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 재고 목록 검색 조건 (API 목록 "재고 목록"). 주지 않은 조건은 보지 않는다.
 *
 * @param keyword Item Code·제품명에 들어 있는 글자(대소문자 무시)
 * @param includeZero 수량 0인 줄도 보일지
 * @param internalOnly 자사 창고 위치만(창고 재고, 13.4). 홈 품목군 카드와 같은 범위
 */
public record StockFilter(
        UUID productId,
        UUID categoryId,
        UUID warehouseId,
        UUID locationId,
        List<StockCondition> conditions,
        OwnerType ownerType,
        UUID ownerPartnerId,
        String keyword,
        boolean includeZero,
        boolean internalOnly) {

    public StockFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        conditions = conditions == null ? List.of() : List.copyOf(conditions);
    }
}
