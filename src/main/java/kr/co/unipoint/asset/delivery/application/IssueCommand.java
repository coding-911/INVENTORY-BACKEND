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
 * @param bundle 구성 묶음 납품이면 묶음과 세트 수. 아니면 null
 */
public record IssueCommand(
        LocalDate businessDate,
        UUID tradeDocumentId,
        String place,
        String referenceNo,
        String note,
        Bundle bundle,
        List<Line> lines) {

    public IssueCommand {
        lines = List.copyOf(lines);
    }

    /** @param setQuantity 1 이상. 온전한 세트만 센다(#90) */
    public record Bundle(UUID bundleId, int setQuantity) {}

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
