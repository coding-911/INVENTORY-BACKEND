package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Receipt;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ReceiptLine;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주 외 입고 (API 목록 "발주 없이 입고 (비정상 입고)", 기능별 가이드 C4, 재고 원장 처리 규칙 #9, INV-77). 유형 UNPLANNED_RECEIPT. 발주에 연결하지 않고
 * 자사 창고 위치에 검수 대기로 넣는다. 원장 줄에 거래 품목을 적지 않는다(#82). 저장하면 같은 트랜잭션에서 확인 요청({@code UNPLANNED_RECEIPT})을 만들고,
 * 확인 전에도 다음 처리는 막지 않는다.
 */
@Service
public class UnplannedReceiptService {

    private final StockLedger ledger;
    private final InventoryReceipts receipts;
    private final PartnerLookup partners;
    private final ReviewRequests reviews;

    UnplannedReceiptService(
            StockLedger ledger, InventoryReceipts receipts, PartnerLookup partners, ReviewRequests reviews) {
        this.ledger = ledger;
        this.receipts = receipts;
        this.partners = partners;
        this.reviews = reviews;
    }

    /** @param reviewRequestId 같이 만든 확인 요청 */
    public record Result(UUID transactionId, UUID reviewRequestId) {}

    /**
     * 검사 순서: 업무 날짜 → 거래처(없음 400, 사용 중지 400) → 발주 입고와 같음(제품 → 시리얼 수 → 위치 → 실사 잠금 → 시리얼 겹침).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일 지난 날짜·실사 중 범위에도 넣는다
     */
    @Transactional
    public Result receive(UnplannedReceiptCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        ledger.checkDate(command.businessDate(), canCorrectRecords);
        Boolean active = partners.lockActive(command.counterpartyPartnerId())
                .orElseThrow(() -> BusinessException.invalidField("counterpartyPartnerId", "NOT_FOUND", "없는 거래처입니다"));
        if (!active) {
            throw BusinessException.invalidField("counterpartyPartnerId", "INACTIVE", "사용 중지된 거래처입니다");
        }
        Receipt receipt = new Receipt(
                command.businessDate(),
                null, // 출처 없음: 발주에 연결하지 않고 관련 발주는 바깥 번호로 적는다
                null,
                command.counterpartyPartnerId(),
                command.referenceNo(),
                command.note(),
                command.lines().stream()
                        .map(line -> new ReceiptLine(
                                null,
                                line.productId(),
                                line.locationId(),
                                StockCondition.INSPECTION,
                                line.quantity(),
                                line.serialNos()))
                        .toList());
        UUID transactionId = receipts.post(
                TransactionType.UNPLANNED_RECEIPT,
                receipt,
                t -> t.because(command.reasonCode().name(), command.reason()),
                requestId,
                canCorrectRecords,
                actorId);
        String partnerName = partners.namesOf(List.of(command.counterpartyPartnerId()))
                .getOrDefault(command.counterpartyPartnerId(), "");
        UUID reviewRequestId = reviews.requestCheck(
                ReviewRequests.UNPLANNED_RECEIPT,
                ReviewRequests.TARGET_STOCK_TRANSACTION,
                transactionId,
                "발주 외 입고 · " + partnerName + " · " + command.reason().strip(),
                actorId);
        return new Result(transactionId, reviewRequestId);
    }
}
