package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 초기 재고 넣기 (API 목록 "초기 재고 넣기").
 *
 * @param businessDate 기준일과 같아야 한다
 */
public record OpeningCommand(LocalDate businessDate, String note, List<Line> lines) {

    public OpeningCommand {
        lines = List.copyOf(lines);
    }

    /**
     * @param loanLineId 대차가 걸린 재고(타사 소유, 대여처·고객사 현장)의 대차 품목. 그 밖의 재고면 null
     * @param serials 시리얼 제품이면 수량만큼. 아니면 비운다
     */
    public record Line(
            UUID productId,
            UUID locationId,
            StockCondition stockCondition,
            OwnerType ownerType,
            UUID ownerPartnerId,
            int quantity,
            UUID loanLineId,
            List<Serial> serials) {

        public Line {
            serials = serials == null ? List.of() : List.copyOf(serials);
        }
    }

    /** @param serialNo null이나 빈 값이면 미확인(UNKNOWN) 장비 */
    public record Serial(String serialNo, String note) {}
}
