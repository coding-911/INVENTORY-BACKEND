package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 발주 입고 (API 목록 "발주 입고"). */
public record ReceiptCommand(
        LocalDate businessDate, UUID tradeDocumentId, String referenceNo, String note, List<Line> lines) {

    public ReceiptCommand {
        lines = List.copyOf(lines);
    }

    /**
     * @param serialNos 시리얼 제품이면 수량만큼(미확인은 null). 아니면 비운다
     * @param replacesEquipmentIds serialNos와 같은 순서로, 그 장비가 대신하는 반품 장비(없으면 null). 비우면 모두 없음
     * @param closeReason 있으면 이 입고 뒤 남은 잔량을 마감한다
     */
    public record Line(
            UUID tradeLineId,
            UUID locationId,
            StockCondition stockCondition,
            int quantity,
            List<String> serialNos,
            List<UUID> replacesEquipmentIds,
            String closeReason) {

        public Line {
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
            replacesEquipmentIds = replacesEquipmentIds == null
                    ? List.of()
                    : Collections.unmodifiableList(new ArrayList<>(replacesEquipmentIds));
        }
    }
}
