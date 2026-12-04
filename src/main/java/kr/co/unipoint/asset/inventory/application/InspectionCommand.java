package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 검수 판정 (API 목록 "검수 판정"). 같은 위치 안에서 상태만 바꾼다. */
public record InspectionCommand(LocalDate businessDate, String note, List<Line> lines) {

    public InspectionCommand {
        lines = List.copyOf(lines);
    }

    /**
     * @param equipmentIds 시리얼 제품이면 판정할 장비(수량만큼). 아니면 비운다
     * @param reason 정상 → 불량이면 필수
     */
    public record Line(
            UUID productId,
            UUID locationId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            StockCondition fromCondition,
            StockCondition toCondition,
            int quantity,
            List<UUID> equipmentIds,
            String reason) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
