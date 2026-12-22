package kr.co.unipoint.asset.cost.web.response;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.OpeningCostBasis;

/**
 * 응답 객체 {@code OpeningCost} (API 명세서 3절): 초기 재고 원장 행과 그 단가. 금액은 문자열이고, 단가가 없으면 금액 항목이 null이다.
 *
 * @param product 원장 행에 남은 당시 Item Code·제품명
 * @param equipment 시리얼 장비 행이면 장비
 * @param amountKrw 원화 환산 단가 × 수량, 원 단위 반올림(#79)
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때 넣은 날
 * @param attributionPeriod 귀속월({@code 2026-10}). 단가가 없으면 null
 * @param locked 귀속월이 마감돼 바꾸거나 비울 수 없음(#103)
 * @param version 단가가 없으면 null
 */
public record OpeningCostResponse(
        UUID ledgerEntryId,
        UUID transactionId,
        String transactionNo,
        LocalDate businessDate,
        ProductRef product,
        LocationRef location,
        String stockCondition,
        EquipmentRef equipment,
        int quantity,
        String unitCost,
        String currency,
        String exchangeRate,
        LocalDate exchangeRateDate,
        String unitCostKrw,
        String amountKrw,
        String note,
        OpeningCostBasis attributionBasis,
        LocalDate attributionDate,
        String attributionPeriod,
        boolean locked,
        Integer version) {

    /** @param unit 제품 단위(예: EA) */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

    public record LocationRef(UUID id, String locationCode, String locationName, String locationType) {}

    public record EquipmentRef(UUID id, String serialNo) {}
}
