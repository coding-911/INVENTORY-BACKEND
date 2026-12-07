package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.inventory.application.AdjustmentCommand;
import kr.co.unipoint.asset.inventory.application.ErrorAdjustmentService;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.web.request.AdjustmentRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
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

/** 재고 조정 (API 목록 "재고 조정 (이번 달 조정)"). {@code STOCK_ADJUST}, 중복 요청 키 필수. */
@RestController
@RequestMapping("/api/v1/inventory")
class AdjustmentController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final ErrorAdjustmentService service;
    private final StockQueryService queryService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    AdjustmentController(
            ErrorAdjustmentService service,
            StockQueryService queryService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper) {
        this.service = service;
        this.queryService = queryService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 오류 조정: 마감된 달의 처리가 틀렸으면 그달은 그대로 두고 열린 달에 조정한다(가이드 I3). 유형 {@code ADJUSTMENT}, 출처 {@code source}는 원래 처리({@code
     * STOCK_TRANSACTION}), 사유 코드 {@code ERROR_CORRECTION}. 원래 처리가 열린 달이면 400({@code sourceTransactionId} {@code NOT_CLOSED}):
     * 열린 달의 처리는 취소·정정한다. 실사 차이 조정은 실사 승인에서 만든다. 201, 만든 처리 묶음.
     */
    @PostMapping("/adjustment")
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<StockTransactionResponse>> adjust(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody AdjustmentRequest request) {
        AdjustmentCommand command = new AdjustmentCommand(
                request.businessDate(),
                request.sourceTransactionId(),
                request.reason(),
                request.note(),
                request.lines().stream()
                        .map(line -> new AdjustmentCommand.Line(
                                line.productId(),
                                line.locationId(),
                                line.stockCondition(),
                                line.ownerType(),
                                line.ownerPartnerId(),
                                line.quantityDelta(),
                                line.tradeLineId(),
                                line.equipmentIds(),
                                line.serials()))
                        .toList());
        boolean canCorrectRecords = user.permissions().contains(RECORD_CORRECT);
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key, user.id(), "inventory.adjustment", request, () -> {
                    UUID id = service.adjust(command, key.toString(), canCorrectRecords, user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(mapper.toResponse(queryService.transaction(id))));
                });
    }
}
