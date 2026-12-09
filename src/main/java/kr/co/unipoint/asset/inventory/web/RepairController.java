package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.util.UUID;
import java.util.function.Supplier;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.application.RepairCommand;
import kr.co.unipoint.asset.inventory.application.RepairService;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.web.request.RepairInRequest;
import kr.co.unipoint.asset.inventory.web.request.RepairOutRequest;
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

/** 수리 보내기·받기 (API 목록 "수리 보내기", "수리 받기 (다른 시리얼 포함)"). {@code STOCK_OPERATE}, 중복 요청 키 필수. */
@RestController
@RequestMapping("/api/v1/inventory")
class RepairController {

    private static final String RECORD_CORRECT = "RECORD_CORRECT";

    private final RepairService service;
    private final StockQueryService queryService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    RepairController(
            RepairService service,
            StockQueryService queryService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper) {
        this.service = service;
        this.queryService = queryService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 자사 창고의 정상·불량 재고를 수리처(외부 위치, 유형 REPAIR)에 수리 중으로 옮긴다(유형 REPAIR_OUT, 짝 줄). 회사 자산은 그대로고 장비는 수리 중이 된다. 정상
     * 재고를 보내 배정보다 적어지면 {@code ALLOCATION_SHORTAGE}. 검사 순서·오류는 {@link RepairService#repairOut}. 201.
     */
    @PostMapping("/repair-out")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> repairOut(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody RepairOutRequest request) {
        RepairCommand.Out command = new RepairCommand.Out(
                request.businessDate(),
                request.repairLocationId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new RepairCommand.OutLine(
                                line.productId(),
                                line.fromLocationId(),
                                line.stockCondition(),
                                ownerOrOwn(line.ownerType()),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList());
        return created(
                key,
                user,
                "inventory.repair-out",
                request,
                () -> service.repairOut(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /**
     * 수리처의 수리 중 재고를 자사 창고에 검수 대기로 받는다(유형 REPAIR_IN, 짝 줄). 다른 시리얼로 돌아오면 새 장비를 만들고 원래 장비는 교체됨으로 끝내 보증을
     * 승계한다. 수리처 재고보다 많이 받으면 {@code STOCK_INSUFFICIENT}. 검사 순서·오류는 {@link RepairService#repairIn}. 201.
     */
    @PostMapping("/repair-in")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockTransactionResponse>> repairIn(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody RepairInRequest request) {
        RepairCommand.In command = new RepairCommand.In(
                request.businessDate(),
                request.repairLocationId(),
                request.toLocationId(),
                request.sourceTransactionId(),
                request.note(),
                request.lines().stream()
                        .map(line -> new RepairCommand.InLine(
                                line.productId(),
                                ownerOrOwn(line.ownerType()),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.equipment() == null
                                        ? null
                                        : line.equipment().stream()
                                                .map(e -> new RepairCommand.Returned(e.equipmentId(), e.newSerialNo()))
                                                .toList()))
                        .toList());
        return created(
                key,
                user,
                "inventory.repair-in",
                request,
                () -> service.repairIn(command, key.toString(), canCorrectRecords(user), user.id()));
    }

    /** 중복 요청 키로 감싸 처리하고, 만든 묶음을 줄과 함께 다시 읽어 201로 돌려준다. */
    @SuppressWarnings("unchecked")
    private ResponseEntity<ApiResponse<StockTransactionResponse>> created(
            UUID key, LoginUser user, String action, Object request, Supplier<UUID> work) {
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                action,
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(mapper.toResponse(queryService.transaction(work.get())))));
    }

    private static boolean canCorrectRecords(LoginUser user) {
        return user.permissions().contains(RECORD_CORRECT);
    }

    private static OwnerType ownerOrOwn(OwnerType ownerType) {
        return ownerType == null ? OwnerType.OWN : ownerType;
    }
}
