package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import kr.co.unipoint.asset.loan.application.Refs.ConvertedDocumentRef;
import kr.co.unipoint.asset.loan.application.Refs.EquipmentRef;
import kr.co.unipoint.asset.loan.application.Refs.LoanTransactionRef;
import kr.co.unipoint.asset.loan.application.Refs.ProductRef;
import kr.co.unipoint.asset.loan.application.Refs.UserRef;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.loan.domain.SettlementStatus;

/**
 * 대차 정산 기록 하나 (#83).
 *
 * @param lineNo 대차 품목 줄 번호
 * @param product 실제로 주고받은 제품
 * @param equipment 시리얼 제품이면 그 장비(상환은 보낸 우리 장비), 아니면 null
 * @param transaction 재고가 움직였으면 그 처리 묶음(취소는 처리 이력에서), 아니면 null
 * @param tradeDocument ② 전환이면 그 거래 문서
 * @param cancelReason 처리 묶음 없이 취소했으면 그 사유. 반려·거둠이면 그 사유
 * @param reviewRequestId 동급 모델 승인 요청으로 만든 기록이면 그 요청, 아니면 null
 */
public record LoanSettlementView(
        UUID id,
        int lineNo,
        ProductRef product,
        EquipmentRef equipment,
        int quantity,
        SettlementMethod method,
        SettlementStatus status,
        LocalDate settledDate,
        LoanTransactionRef transaction,
        ConvertedDocumentRef tradeDocument,
        String note,
        String cancelReason,
        UUID reviewRequestId,
        OffsetDateTime createdAt,
        UserRef createdBy) {}
