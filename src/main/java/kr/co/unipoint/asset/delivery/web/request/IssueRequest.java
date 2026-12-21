package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 창고 출고 요청 (API 목록 "창고 출고").
 *
 * @param businessDate 납품일
 * @param tradeDocumentId 확정된 매출 문서
 * @param place 납품 장소
 * @param referenceNo 거래명세서 번호
 * @param bundle 구성 묶음 납품이면 묶음과 세트 수. 품목은 그 묶음의 구성품만, 구성품마다 세트당 수량 × 세트 수까지(줄일 수만 있음)
 */
public record IssueRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID tradeDocumentId,
        @Size(max = 300) String place,
        @Size(max = 100) String referenceNo,
        String note,
        @Valid IssueBundle bundle,
        @NotEmpty List<@NotNull @Valid IssueLine> lines) {

    /**
     * @param bundleId 사용 중인 구성 묶음
     * @param setQuantity 세트 수, 1 이상
     */
    public record IssueBundle(
            @NotNull UUID bundleId, @NotNull @Positive Integer setQuantity) {}

    /**
     * @param locationId 자사 창고 위치. 그 위치의 정상 재고를 내보낸다
     * @param ownerType 없으면 OWN
     * @param ownerPartnerId 타사 소유면 소유 업체
     * @param equipmentIds 시리얼 제품이면 내보낼 장비(수량만큼). 아니면 비운다
     */
    public record IssueLine(
            @NotNull UUID tradeLineId,
            @NotNull UUID locationId,
            OwnerType ownerType,
            UUID ownerPartnerId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
