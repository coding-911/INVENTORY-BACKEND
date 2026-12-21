package kr.co.unipoint.asset.inventory.application;

import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionRef;

/**
 * 처리 줄 목록의 한 줄 (응답 객체 {@code StockTransactionLine}, API 명세서 3절).
 *
 * @param reversedByTransactionId 이 줄을 취소한 처리. 없으면 null
 * @param correctedByTransactionId 이 줄의 묶음을 정정해 다시 기록한 처리. 없으면 null
 */
public record StockTransactionLineView(
        TransactionRef transaction, LedgerLineView line, UUID reversedByTransactionId, UUID correctedByTransactionId) {

    StockTransactionLineView withSerial(Map<UUID, String> serials) {
        return new StockTransactionLineView(
                transaction, line.withSerial(serials), reversedByTransactionId, correctedByTransactionId);
    }
}
