package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * 거래 문서의 품목 단가.
 *
 * @param totalAmountKrw 단가가 있는 품목 금액의 합(원화 환산)
 * @param missingCount 단가가 없는 품목 수
 * @param lines 빼지 않은 품목, 줄 번호 순
 */
public record TradeDocumentPricesView(
        UUID documentId, BigDecimal totalAmountKrw, int missingCount, List<LinePriceView> lines) {}
