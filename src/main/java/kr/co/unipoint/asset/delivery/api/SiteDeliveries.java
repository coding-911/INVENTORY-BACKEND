package kr.co.unipoint.asset.delivery.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 임시 설치 납품 전환 (재고 원장 처리 규칙 13.9). 차입의 정산 방식을 ③에서 ①②로 바꿀 때 고객사 현장에 임시 설치된 빌려 온 재고를 그 자리에서 매출 납품으로
 * 바꾼다. loan이 부르고 delivery가 구현한다. 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface SiteDeliveries {

    /**
     * 창고 출고와 같은 검사로 납품 회차(경로 WAREHOUSE)와 출고 처리 묶음(ISSUE)을 만든다. 출고 위치는 고객사 현장이고 소유는 {@code ownerPartnerId} 업체다
     * ({@code InventoryCommands#issueFromSite}). 오류의 필드 이름은 창고 출고와 같다({@code tradeDocumentId}, {@code lines[i]}).
     *
     * @return 만든 납품 회차 id
     */
    UUID deliverInstalled(SiteDelivery delivery, String requestId, boolean canCorrectRecords, UUID actorId);

    /** @param ownerPartnerId 빌려준 업체(재고 소유) */
    record SiteDelivery(
            LocalDate businessDate,
            UUID tradeDocumentId,
            String place,
            String note,
            UUID ownerPartnerId,
            List<Line> lines) {

        public SiteDelivery {
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param locationId 고객사 현장 위치
     * @param equipmentIds 시리얼 제품이면 수량만큼. 아니면 비운다
     */
    record Line(UUID tradeLineId, UUID locationId, int quantity, List<UUID> equipmentIds) {

        public Line {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
        }
    }
}
