package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 재고 조정 중 오류 조정 (#63).
 *
 * @param sourceTransactionId 바로잡는 원래 처리. 마감된 달의 확정된 처리
 * @param reason 사유(필수)
 */
public record AdjustmentCommand(
        LocalDate businessDate, UUID sourceTransactionId, String reason, String note, List<Line> lines) {

    public AdjustmentCommand {
        lines = List.copyOf(lines);
    }

    /**
     * @param quantityDelta 0이 아님. 늘리면 +, 줄이면 −
     * @param tradeLineId 원래 처리가 발주 입고면 그 발주 품목(선택). 있으면 그 품목의 처리 수량도 같은 만큼 고친다(#62)
     * @param equipmentIds 시리얼 제품을 줄이면 뺄 장비(수량만큼). 아니면 비운다
     * @param serialNos 시리얼 제품을 늘리면 새 장비의 시리얼(수량만큼, 모르면 빈 값). 아니면 비운다
     */
    public record Line(
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantityDelta,
            UUID tradeLineId,
            List<UUID> equipmentIds,
            List<String> serialNos) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
        }
    }
}
