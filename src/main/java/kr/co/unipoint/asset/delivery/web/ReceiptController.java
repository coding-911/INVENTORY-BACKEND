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
import kr.co.unipoint.asset.delivery.web.request.ReceiptCorrectionRequest;
import kr.co.unipoint.asset.delivery.web.request.ReceiptRequest;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Corrected;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.web.response.CorrectionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponses;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 발주 입고와 그 정정 (API 목록 "발주 입고", "발주 입고 정정"). {@code STOCK_OPERATE}, 잔량 마감까지 하면 {@code CLOSING}도. {@code Idempotency-Key}가 필수다. */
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
        ReceiptCommand command = command(request);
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

    /**
     * 발주 입고 정정: 원래 입고의 남은 줄을 모두 취소하고 같은 트랜잭션에서 본문으로 다시 입고한다. 같은 문서면 잔량 마감된 품목·완료된 문서에도 취소로 되돌린 수량까지
     * 다시 넣는다. 원래 묶음이 없거나 발주 입고가 아니면 404. 취소 검사·오류는 처리 취소, 다시 입고는 발주 입고와 같다. 201.
     */
    @PostMapping("/receipt/{transactionId}/correction")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<CorrectionResponse>> correct(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID transactionId,
            @Valid @RequestBody ReceiptCorrectionRequest request) {
        ReceiptCommand command = command(request.receipt());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        boolean canClose = user.permissions().contains(CLOSING);
        return (ResponseEntity<ApiResponse<CorrectionResponse>>) idempotency.execute(
                key, user.id(), "delivery.receipt.correction", new CorrectionKey(transactionId, request), () -> {
                    Corrected ids = receiptService.correct(
                            transactionId,
                            request.reason(),
                            command,
                            key.toString(),
                            canCorrectRecords,
                            canClose,
                            user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new CorrectionResponse(
                                    transactions.find(ids.reversalId()), transactions.find(ids.correctionId()))));
                });
    }

    /** 같은 중복 요청 키로 다른 묶음을 정정하지 않게 묶음 id까지 비교한다. */
    private record CorrectionKey(UUID transactionId, ReceiptCorrectionRequest request) {}

    private static ReceiptCommand command(ReceiptRequest request) {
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
                    line.serials() == null
                            ? List.of()
                            : line.serials().stream()
                                    .map(ReceiptRequest.ReceiptSerial::replacesEquipmentId)
                                    .toList(),
                    closeReason));
        }
        return new ReceiptCommand(
                request.businessDate(), request.tradeDocumentId(), request.referenceNo(), request.note(), lines);
    }
}
