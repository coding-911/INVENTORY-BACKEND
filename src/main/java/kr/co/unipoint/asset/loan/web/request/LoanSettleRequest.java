package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.api.StockCondition;

/**
 * 대차 정산 요청 (API 목록 "대차 정산"). 방식·방향은 문서의 것을 쓴다.
 *
 * @param tradeDocumentId ② 전환이면 필수: 차입은 그 업체의 확정 매입 문서, 대여는 확정 매출 문서. 한 대차는 한 문서로만 전환한다
 * @param reviewerId 동급 모델 줄이 있으면 필수: 승인할 {@code APPROVE} 권한자(본인 가능)
 */
public record LoanSettleRequest(
        @NotNull @MinDate LocalDate businessDate,
        UUID tradeDocumentId,
        UUID reviewerId,
        @Size(max = 1000) String note,
        @NotEmpty List<@NotNull @Valid LoanSettleLine> lines) {

    /**
     * @param fromLocationId 나가는 위치. 차입 상환: 자사 창고(우리 재고), 차입 반환·전환: 지금 있는 자사 창고·수리처(반환은 고객사 현장도), 대여 쪽: 그 업체의
     *     대여처. 차입 전환에서 이미 내보낸(납품 등) 것이면 비운다
     * @param toLocationId 대여 회수·현물 회수에서 받을 자사 창고 위치(검수 대기로 받는다)
     * @param stockCondition 차입 반환·전환에서 나가는 재고 상태. 비우면 정상
     * @param equipmentIds 시리얼 제품이면 나가는 장비 수량만큼(차입 상환은 우리 장비, 그 밖에는 이 대차로 받거나 내보낸 장비)
     * @param serialNos 대여 현물 회수에서 받는 장비의 시리얼(시리얼 제품이면 수량만큼, 모르면 빈 값). 그 밖에는 비운다
     * @param tradeLineId ② 전환이면 필수: 같은 제품의 거래 품목
     * @param settledProductId ① 현물에서 대차 품목과 다른 제품(동급 모델)으로 정산하면 그 제품: 차입 상환은 보내는 우리 제품(장비도 그 제품), 대여 현물 회수는
     *     받는 제품(시리얼도 그 제품). 있으면 요청 전체가 승인 대기가 된다
     */
    public record LoanSettleLine(
            @NotNull UUID loanLineId,
            @NotNull @Positive Integer quantity,
            UUID fromLocationId,
            UUID toLocationId,
            StockCondition stockCondition,
            List<@NotNull UUID> equipmentIds,
            List<@Size(max = 100) String> serialNos,
            UUID tradeLineId,
            UUID settledProductId) {}
}
