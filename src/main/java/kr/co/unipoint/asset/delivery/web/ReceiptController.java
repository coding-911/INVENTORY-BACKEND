package kr.co.unipoint.asset.delivery.web;

import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.delivery.application.ReceiptCommand;
import kr.co.unipoint.asset.delivery.application.ReceiptService;
import kr.co.unipoint.asset.delivery.web.request.ReceiptRequest;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 발주 입고 (API 목록 "발주 입고"). {@code STOCK_OPERATE}, 잔량 마감까지 하면 {@code CLOSING}도. {@code Idempotency-Key}가 필수다. */
@RestController
@RequestMapping("/api/v1/delivery")
class ReceiptController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";
    private static final String CLOSING = "CLOSING";

    private final ReceiptService receiptService;
    private final StockTransactionResponses transactions;
    private final IdempotencyExecutor idempotency;

    ReceiptController(
            ReceiptService receiptService, StockTransactionResponses transactions, IdempotencyExecutor idempotency) {
        this.receiptService = receiptService;
        this.transactions = transactions;
        this.idempotency = idempotency;
    }

    /**
     * 확정된 발주서·선발주의 품목으로 입고한다(부분 입고 가능). 잔량보다 많으면 400 {@code RECEIPT_EXCEEDS_REMAINING}({@code details}에 잔량과 초과분
     * 처리 방법 {@code INCREASE_ORDER}·{@code UNPLANNED_RECEIPT}·{@code REJECT}). 모든 품목의 잔량이 0이 되면 문서가 완료된다.
     */
    @PostMapping("/receipt")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<StockTransactionResponse>> receive(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody ReceiptRequest request) {
        List<ReceiptCommand.Line> lines = new ArrayList<>();
        for (int i = 0; i < request.lines().size(); i++) {
            ReceiptRequest.ReceiptLine line = request.lines().get(i);
            String closeReason = null;
            if (Boolean.TRUE.equals(line.closeRemaining())) {
                if (line.closeReason() == null || line.closeReason().isBlank()) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].closeReason", "REQUIRED", "잔량 마감 사유를 넣어 주세요");
                }
                closeReason = line.closeReason().strip();
            }
            lines.add(new ReceiptCommand.Line(
                    line.tradeLineId(),
                    line.locationId(),
                    line.stockCondition() == null ? StockCondition.INSPECTION : line.stockCondition(),
                    line.quantity(),
                    line.serials() == null
                            ? List.of()
                            : line.serials().stream()
                                    .map(ReceiptRequest.ReceiptSerial::serialNo)
                                    .toList(),
                    closeReason));
        }
        ReceiptCommand command = new ReceiptCommand(
                request.businessDate(), request.tradeDocumentId(), request.referenceNo(), request.note(), lines);
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        boolean canClose = user.permissions().contains(CLOSING);
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                "delivery.receipt",
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(transactions.find(receiptService.receive(
                                command, key.toString(), canCorrectRecords, canClose, user.id())))));
    }
}
