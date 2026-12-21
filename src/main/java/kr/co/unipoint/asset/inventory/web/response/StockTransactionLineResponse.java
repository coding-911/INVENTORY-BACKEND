package kr.co.unipoint.asset.inventory.web.response;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionRef;

/**
 * 응답 객체 {@code StockTransactionLine} (API 명세서 3절). 처리 줄 목록의 한 행.
 *
 * @param transaction 줄이 속한 처리 묶음
 * @param reversedByTransactionId 이 줄을 취소한 처리. 없으면 null
 * @param correctedByTransactionId 이 줄의 묶음을 정정해 다시 기록한 처리. 없으면 null
 */
public record StockTransactionLineResponse(
        TransactionRef transaction,
        LedgerLineResponse line,
        UUID reversedByTransactionId,
        UUID correctedByTransactionId) {}
