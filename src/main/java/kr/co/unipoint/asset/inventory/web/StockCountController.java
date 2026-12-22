package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.application.StockCountCommand;
import kr.co.unipoint.asset.inventory.application.StockCountFilter;
import kr.co.unipoint.asset.inventory.application.StockCountService;
import kr.co.unipoint.asset.inventory.application.StockCountService.Submitted;
import kr.co.unipoint.asset.inventory.application.StockCountView;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;
import kr.co.unipoint.asset.inventory.web.request.StockCountCancelRequest;
import kr.co.unipoint.asset.inventory.web.request.StockCountLinesRequest;
import kr.co.unipoint.asset.inventory.web.request.StockCountPrepareRequest;
import kr.co.unipoint.asset.inventory.web.request.StockCountSubmitRequest;
import kr.co.unipoint.asset.inventory.web.request.StockCountVersionRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockCountResponse;
import kr.co.unipoint.asset.inventory.web.response.StockCountSubmitResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 실사 (API 목록 "실사 목록", "실사 준비", "실사 상세", "실사 시작", "실사 수량 입력", "실사 제출", "실사 취소"). 조회는 누구나, 나머지는 {@code
 * STOCK_OPERATE}. 시작·제출은 {@code Idempotency-Key}가 필수다. 차이 승인·반려는 대기함({@code APPROVE})에서 한다.
 */
@RestController
@RequestMapping("/api/v1/inventory/stock-count")
class StockCountController {

    private final StockCountService service;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;

    StockCountController(StockCountService service, IdempotencyExecutor idempotency, InventoryResponseMapper mapper) {
        this.service = service;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 품목({@code lines}) 없이 준다.
     *
     * @param status 여러 개 가능
     * @param warehouseId·locationId·categoryId·productId 범위가 이 창고·위치·품목군·제품과 겹치는 실사
     * @param countNo 실사 번호에 들어 있는 글자
     * @param pageable 정렬할 수 있는 항목: baseDate, countNo, status. 기본 baseDate 내림차순
     */
    @GetMapping
    ApiResponse<PageResponse<StockCountResponse>> list(
            @RequestParam(required = false) List<StockCountStatus> status,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) LocalDate baseDateFrom,
            @RequestParam(required = false) LocalDate baseDateTo,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) String countNo,
            @ParameterObject @SortDefault(sort = "baseDate", direction = Sort.Direction.DESC) Pageable pageable) {
        StockCountFilter filter = new StockCountFilter(
                status, assigneeId, baseDateFrom, baseDateTo, warehouseId, locationId, categoryId, productId, countNo);
        return ApiResponse.ok(PageResponse.from(service.list(filter, pageable).map(mapper::toResponse)));
    }

    /** 범위·품목·시리얼 대조를 넣어 준다. 세는 동안 실사 담당자와 {@code APPROVE}가 없는 사람에게는 장부를 숨긴다(OP2). 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<StockCountResponse> get(@AuthenticationPrincipal LoginUser user, @PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(view(id, user)));
    }

    /** 보는 사람에 맞춰 장부를 숨긴다(OP2, {@link StockCountView#forViewer}). */
    private StockCountView view(UUID id, LoginUser user) {
        return service.get(id).forViewer(user.id(), user.permissions().contains("APPROVE"));
    }

    /** 준비. 오류는 {@link StockCountService#prepare}. 201. */
    @PostMapping
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ResponseEntity<ApiResponse<StockCountResponse>> prepare(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody StockCountPrepareRequest request) {
        StockCountCommand.Prepare command = new StockCountCommand.Prepare(
                request.scopes().stream()
                        .map(s -> new StockCountCommand.Scope(
                                s.warehouseId(), s.locationId(), s.categoryId(), s.productId()))
                        .toList(),
                request.baseDate(),
                request.assigneeId(),
                request.note());
        UUID id = service.prepare(command, user.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(mapper.toResponse(view(id, user))));
    }

    /** 시작(범위 잠금). 기준일 당일에만. 오류는 {@link StockCountService#start}. */
    @PostMapping("/{id}/start")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<StockCountResponse>> start(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody StockCountVersionRequest request) {
        return (ResponseEntity<ApiResponse<StockCountResponse>>) idempotency.execute(
                key, user.id(), "inventory.stock-count.start", new Keyed(id, request), () -> {
                    service.start(id, request.version(), user.id());
                    return ResponseEntity.ok(ApiResponse.ok(mapper.toResponse(view(id, user))));
                });
    }

    /** 수량 입력. 진행 중에만. 오류는 {@link StockCountService#enter}. */
    @PatchMapping("/{id}/line")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<StockCountResponse> enter(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody StockCountLinesRequest request) {
        List<StockCountCommand.Line> lines = request.lines().stream()
                .map(l -> new StockCountCommand.Line(
                        l.lineId(),
                        l.productId(),
                        l.locationId(),
                        l.stockCondition(),
                        l.ownerType(),
                        l.ownerPartnerId(),
                        l.countedQuantity(),
                        Boolean.TRUE.equals(l.recounted()),
                        l.note(),
                        l.serials()))
                .toList();
        service.enter(id, request.version(), lines, user.id());
        return ApiResponse.ok(mapper.toResponse(view(id, user)));
    }

    /** 제출. 차이가 없으면 바로 끝나고, 있으면 승인 요청을 만든다. 오류는 {@link StockCountService#submit}. */
    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<StockCountSubmitResponse>> submit(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody StockCountSubmitRequest request) {
        return (ResponseEntity<ApiResponse<StockCountSubmitResponse>>) idempotency.execute(
                key, user.id(), "inventory.stock-count.submit", new Keyed(id, request), () -> {
                    Submitted submitted = service.submit(id, request.version(), request.reviewerId(), user.id());
                    return ResponseEntity.ok(ApiResponse.ok(new StockCountSubmitResponse(
                            mapper.toResponse(view(id, user)), submitted.reviewRequestId())));
                });
    }

    /** 취소. 끝난 실사는 취소할 수 없다. 오류는 {@link StockCountService#cancel}. */
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    ApiResponse<StockCountResponse> cancel(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody StockCountCancelRequest request) {
        service.cancel(id, request.version(), request.reason(), user.id());
        return ApiResponse.ok(mapper.toResponse(view(id, user)));
    }

    /** 같은 중복 요청 키로 다른 실사를 처리하지 않게 실사 id까지 비교한다. */
    private record Keyed(UUID id, Object request) {}
}
