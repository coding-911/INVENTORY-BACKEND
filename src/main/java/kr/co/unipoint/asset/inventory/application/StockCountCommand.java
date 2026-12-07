package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.StockCountScopeType;

/** 실사 요청 값 (API 목록 "실사 준비", "실사 수량 입력"). */
public final class StockCountCommand {

    private StockCountCommand() {}

    /** 실사 준비. */
    public record Prepare(
            StockCountScopeType scopeType, List<Scope> scopes, LocalDate baseDate, UUID assigneeId, String note) {}

    /**
     * 범위 한 줄. 위치 범위면 창고나 위치, 제품 범위면 품목군이나 제품이 있어야 하고 다른 칸은 더 좁힐 때만 쓴다. 창고와 위치, 품목군과 제품은 하나만 넣는다.
     */
    public record Scope(UUID warehouseId, UUID locationId, UUID categoryId, UUID productId) {}

    /**
     * 품목 한 줄의 입력. 있는 품목은 {@code lineId}로, 장부에 없던 품목은 재고 키(제품·위치·상태·소유)로 가리킨다.
     *
     * @param serials 시리얼 제품이면 실물 수량만큼(읽지 못했거나 미확인이면 빈 값). 아니면 비운다
     */
    public record Line(
            UUID lineId,
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int countedQuantity,
            boolean recounted,
            String note,
            List<String> serials) {

        public Line {
            serials = serials == null
                    ? List.of()
                    : serials.stream().map(s -> s == null ? "" : s.strip()).toList();
        }
    }
}
