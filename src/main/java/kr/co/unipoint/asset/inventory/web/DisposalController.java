package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.inventory.application.DisposalCommand;
import kr.co.unipoint.asset.inventory.application.DisposalService;
import kr.co.unipoint.asset.inventory.application.DisposalService.Result;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.web.request.DisposalRequest;
import kr.co.unipoint.asset.inventory.web.response.DisposalResponse;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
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

/** 폐기 요청 (API 목록 "폐기 요청"). {@code STOCK_OPERATE}, 중복 요청 키 필수. 승인·반려는 승인 대기함(admin)에서 {@code APPROVE}. */
@RestController
@RequestMapping("/api/v1/inventory")
class DisposalController {

    private final DisposalService service;
    private final StockQueryService queryService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    DisposalController(
            DisposalService service,
            StockQueryService queryService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper) {
        this.service = service;
        this.queryService = queryService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 유형 DISPOSAL 묶음을 승인 대기(DRAFT)로 만들고 승인 요청({@code DISPOSAL})을 올린다. 재고는 아직 그대로다. 승인하면 그날 날짜로 다시 검사해 반영하고(재고 −,
     * 장비 폐기), 반려하면 묶음은 반려(REJECTED)로 남는다. 자사 창고 위치가 아니면 400 {@code lines[i].locationId NOT_INTERNAL}, 그 위치의 자사 불량
     * 재고에서 승인 대기 폐기 요청 수량을 뺀 것보다 많으면 {@code STOCK_INSUFFICIENT}, 승인 대기 폐기 요청에 든 장비면 400 {@code
     * lines[i].equipmentIds DISPOSAL_PENDING}, 장비가 그 위치의 불량이 아니면 {@code EQUIPMENT_STATE_INVALID}. 201.
     */
    @PostMapping("/disposal")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<DisposalResponse>> request(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody DisposalRequest request) {
        DisposalCommand command = new DisposalCommand(
                request.reason(),
                request.reviewerId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new DisposalCommand.Line(
                                line.productId(), line.locationId(), line.quantity(), line.equipmentIds()))
                        .toList());
        return (ResponseEntity<ApiResponse<DisposalResponse>>) idempotency.execute(
                key, user.id(), "inventory.disposal", request, () -> {
                    Result result = service.request(command, key.toString(), user.id());
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .body(ApiResponse.created(new DisposalResponse(
                                    mapper.toResponse(queryService.transaction(result.transactionId())),
                                    result.reviewRequestId())));
                });
    }
}
