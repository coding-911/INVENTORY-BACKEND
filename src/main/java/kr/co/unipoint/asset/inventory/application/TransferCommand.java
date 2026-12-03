package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/** 위치 옮기기 (API 목록 "위치 옮기기"). 상태·소유는 바꾸지 않는다. */
public record TransferCommand(LocalDate businessDate, String note, List<Line> lines) {

    public TransferCommand {
        lines = List.copyOf(lines);
    }

    /** @param equipmentIds 시리얼 제품이면 옮길 장비(수량만큼). 아니면 비운다 */
    public record Line(
            UUID productId,
            UUID fromLocationId,
            UUID toLocationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity,
            List<UUID> equipmentIds) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
