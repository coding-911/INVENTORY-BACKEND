package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;

/**
 * 정산 방식 바꾸기 (API 목록 "정산 방식 바꾸기", 13.9). 차입을 ③에서 ①②로 바꿀 때 고객사 현장에 임시 설치된 재고가 있으면 {@code lines}로 매출 납품에
 * 연결한다(창고 출고와 같은 모양). 그 밖에는 {@code lines}를 비운다.
 *
 * @param businessDate 납품일. {@code lines}가 있으면 필수
 * @param tradeDocumentId 매출 문서. {@code lines}가 있으면 필수
 * @param place 납품 장소
 * @param note 납품 회차 비고
 */
public record LoanSettlementMethodRequest(
        @NotNull SettlementMethod settlementMethod,
        @NotBlank String reason,
        @NotNull Integer version,
        @MinDate LocalDate businessDate,
        UUID tradeDocumentId,
        String place,
        String note,
        List<@NotNull @Valid SiteDeliveryLine> lines) {

    /**
     * @param tradeLineId 매출 품목
     * @param locationId 임시 설치된 고객사 현장 위치
     * @param equipmentIds 시리얼 제품이면 수량만큼, 이 대차로 임시 설치된 장비. 아니면 비운다
     */
    public record SiteDeliveryLine(
            @NotNull UUID tradeLineId,
            @NotNull UUID locationId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
