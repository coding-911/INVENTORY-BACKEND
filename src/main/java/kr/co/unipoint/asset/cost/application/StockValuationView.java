package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Page;

/**
 * 창고 재고 평가액: 자사 소유 재고 × 제품별 이동평균 단가 (재고 원장 처리 규칙 14절, #80).
 *
 * @param closedPeriod 마감 때 저장한 값이면 그 달({@code 2026-11}). 지금 계산한 값이면 null
 * @param totalKrw 조건에 맞는 모든 제품(모든 페이지)의 평가액 합계
 * @param unknownQuantity 조건에 맞는 모든 제품의 단가 모르는 수량 합계
 */
public record StockValuationView(
        LocalDate asOfDate, String closedPeriod, BigDecimal totalKrw, int unknownQuantity, Page<Item> items) {

    /**
     * 제품 하나.
     *
     * @param quantity 자사 소유 수량(모든 상태)
     * @param movingAverageKrw 단가를 아는 재고의 원화 이동평균 단가. 단가를 아는 재고가 없으면 null
     * @param amountKrw (수량 − 단가 모르는 수량) × 이동평균, 원 단위 반올림
     * @param unknownQuantity 단가를 모르는 수량. 평가액에 넣지 않는다
     */
    public record Item(
            ProductRef product, int quantity, BigDecimal movingAverageKrw, BigDecimal amountKrw, int unknownQuantity) {}

    /** @param unit 제품 단위(예: EA) */
    public record ProductRef(UUID id, String itemCode, String productName, String unit, String categoryName) {}
}
