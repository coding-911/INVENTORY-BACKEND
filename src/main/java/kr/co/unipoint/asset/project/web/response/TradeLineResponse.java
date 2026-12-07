package kr.co.unipoint.asset.project.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;
import kr.co.unipoint.asset.project.domain.TradeRoute;

/**
 * 응답 객체 {@code TradeLine} (API 명세서 3절).
 *
 * @param remainingQuantity 수량 − 기준일 이전 처리 − 처리 − 마감 (재고 원장 처리 규칙 9.4)
 * @param closedReason 잔량 마감한 품목만
 */
public record TradeLineResponse(
        UUID id,
        int lineNo,
        ProductRef product,
        int quantity,
        int openingFulfilledQuantity,
        int fulfilledQuantity,
        int closedQuantity,
        int remainingQuantity,
        @JsonInclude(JsonInclude.Include.NON_NULL) String closedReason,
        TradeRoute route,
        String note,
        int version) {}
