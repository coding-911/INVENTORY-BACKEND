package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 창고 출고 (API 목록 "창고 출고").
 *
 * @param businessDate 납품일
 * @param place 납품 장소
 */
public record IssueCommand(
        LocalDate businessDate, UUID tradeDocumentId, String place, String referenceNo, String note, List<Line> lines) {

    public IssueCommand {
        lines = List.copyOf(lines);
    }

    /** @param equipmentIds 시리얼 제품이면 내보낼 장비(수량만큼). 아니면 비운다 */
    public record Line(
            UUID tradeLineId,
            UUID locationId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity,
            List<UUID> equipmentIds) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
