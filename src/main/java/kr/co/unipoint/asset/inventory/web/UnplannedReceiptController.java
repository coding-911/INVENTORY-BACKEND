package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.application.UnplannedReceiptCommand;
import kr.co.unipoint.asset.inventory.application.UnplannedReceiptService;
import kr.co.unipoint.asset.inventory.application.UnplannedReceiptService.Result;
import kr.co.unipoint.asset.inventory.web.request.UnplannedReceiptRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.UnplannedReceiptResponse;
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

/** 발주 없이 입고 (API 목록 "발주 없이 입고 (비정상 입고)"). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@RestController
@RequestMapping("/api/v1/inventory")
class UnplannedReceiptController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final UnplannedReceiptService service;
    private final StockQueryService queryService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    UnplannedReceiptController(
            UnplannedReceiptService service,
            StockQueryService queryService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper) {
        this.service = service;
        this.queryService = queryService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 발주 잔량은 바꾸지 않고 자사 창고 위치에 검수 대기로 넣는다. 저장하면 확인 요청이 같이 생긴다(누가 하든). 오류는 발주 입고와 같고, 거래처가 없거나 사용 중지면, 관련 발주가 없거나 매입·선발주가 아니면 400
     * ({@code counterpartyPartnerId}). 201.
     */
    @PostMapping("/unplanned-receipt")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<UnplannedReceiptResponse>> receive(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody UnplannedReceiptRequest request) {
        UnplannedReceiptCommand command = new UnplannedReceiptCommand(
                request.businessDate(),
                request.counterpartyPartnerId(),
                request.tradeDocumentId(),
                request.referenceNo(),
                request.reasonCode(),
                request.reason(),
                request.note(),
                request.reviewerId(),
                request.lines().stream()
                        .map(line -> new UnplannedReceiptCommand.Line(
                                line.productId(), line.locationId(), line.quantity(), line.serials()))
                        .toList());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<UnplannedReceiptResponse>>) idempotency.execute(
                key, user.id(), "inventory.unplanned-receipt", request, () -> {
                    Result result = service.receive(command, key.toString(), canCorrectRecords, user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new UnplannedReceiptResponse(
                                    mapper.toResponse(queryService.transaction(result.transactionId())),
                                    result.reviewRequestId())));
                });
    }
}
