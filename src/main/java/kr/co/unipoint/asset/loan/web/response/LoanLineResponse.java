package kr.co.unipoint.asset.loan.web.response;

import java.util.UUID;
import kr.co.unipoint.asset.loan.application.Refs.ProductRef;

/**
 * 대차 품목 하나.
 *
 * @param movedQuantity 받은(차입)·내보낸(대여) 수량
 * @param remainingQuantity 아직 정산하지 않은 수량(수량 − 정산 수량)
 */
public record LoanLineResponse(
        UUID id,
        int lineNo,
        ProductRef product,
        int quantity,
        int movedQuantity,
        int settledQuantity,
        int remainingQuantity,
        String note) {}
