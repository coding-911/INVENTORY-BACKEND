package kr.co.unipoint.asset.inventory.web;

import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.CsvExport;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.application.ReversalService;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.application.TransactionFilter;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.inventory.web.request.ReversalRequest;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionLineResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 처리 묶음 목록·상세, 처리 줄 목록, 처리 취소 (API 목록 "처리 묶음 목록 (처리 이력)", "처리 묶음 상세 (줄 포함)", "처리 줄 목록", "처리 취소"). 조회는
 * 로그인한 누구나, 취소는 {@code STOCK_OPERATE}(초기 재고 취소는 그리고 {@code STOCK_ADJUST}). 취소는 {@code Idempotency-Key}가 필수다.
 */
@RestController
@RequestMapping("/api/v1/inventory/stock-transaction")
class StockTransactionController {

    private final StockQueryService queryService;
    private final ReversalService reversalService;
    private final IdempotencyExecutor idempotency;
    private final InventoryResponseMapper mapper;
    private final Clock clock;

    StockTransactionController(
            StockQueryService queryService,
            ReversalService reversalService,
            IdempotencyExecutor idempotency,
            InventoryResponseMapper mapper,
            Clock clock) {
        this.clock = clock;
        this.queryService = queryService;
        this.reversalService = reversalService;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    /**
     * 줄({@code lines}) 없이 묶음만 준다. 제품·위치·장비 조건은 그 줄이 하나라도 있는 묶음이다.
     *
     * @param transactionType 여러 개 가능
     * @param transactionNo 처리 번호에 들어 있는 글자
     * @param sourceId 이 업무 기록(거래 문서·대차 문서 등)이 만든 묶음만
     * @param pageable 정렬할 수 있는 항목: businessDate, transactionNo, createdAt. 기본 businessDate 내림차순. 같은 날은 처리한 때(createdAt)도 같은 방향
     */
    @GetMapping
    ApiResponse<PageResponse<StockTransactionResponse>> list(
            @RequestParam(required = false) List<TransactionType> transactionType,
            @RequestParam(required = false) LocalDate businessDateFrom,
            @RequestParam(required = false) LocalDate businessDateTo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID equipmentId,
            @RequestParam(required = false) UUID createdBy,
            @RequestParam(required = false) String transactionNo,
            @RequestParam(required = false) UUID sourceId,
            @ParameterObject @SortDefault(sort = "businessDate", direction = Sort.Direction.DESC) Pageable pageable) {
        TransactionFilter filter = new TransactionFilter(
                transactionType,
                businessDateFrom,
                businessDateTo,
                productId,
                locationId,
                equipmentId,
                createdBy,
                transactionNo,
                sourceId);
        return ApiResponse.ok(
                PageResponse.from(queryService.transactions(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 처리 줄 목록(품목별 보기). 줄마다 한 행이고 묶음 번호·유형·날짜를 함께 준다. 조건은 묶음 목록과 같고, 제품·위치·장비 조건은 그 줄 자체에 건다.
     *
     * @param pageable 정렬할 수 있는 항목: businessDate, transactionNo, itemCode, createdAt. 기본 businessDate 내림차순. 같은 날은 처리한 때(createdAt)도 같은 방향, 같은 묶음은 줄 번호 순서
     */
    @GetMapping("/line")
    ApiResponse<PageResponse<StockTransactionLineResponse>> lines(
            @RequestParam(required = false) List<TransactionType> transactionType,
            @RequestParam(required = false) LocalDate businessDateFrom,
            @RequestParam(required = false) LocalDate businessDateTo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID equipmentId,
            @RequestParam(required = false) UUID createdBy,
            @RequestParam(required = false) String transactionNo,
            @RequestParam(required = false) UUID sourceId,
            @ParameterObject @SortDefault(sort = "businessDate", direction = Sort.Direction.DESC) Pageable pageable) {
        TransactionFilter filter = new TransactionFilter(
                transactionType,
                businessDateFrom,
                businessDateTo,
                productId,
                locationId,
                equipmentId,
                createdBy,
                transactionNo,
                sourceId);
        return ApiResponse.ok(
                PageResponse.from(queryService.lines(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 처리 줄 목록 내보내기(CSV, TB11). 조건·정렬은 처리 줄 목록과 같고 열은 처리 이력 품목별 보기와 같다(처리 번호·유형·처리 날짜·Item Code·제품명·단위·위치·
     * 상태·소유·수량·시리얼·취소). 50,000줄이 넘으면 400 {@code EXPORT_TOO_LARGE}.
     */
    @GetMapping("/line/export")
    ResponseEntity<byte[]> linesExport(
            @RequestParam(required = false) List<TransactionType> transactionType,
            @RequestParam(required = false) LocalDate businessDateFrom,
            @RequestParam(required = false) LocalDate businessDateTo,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID equipmentId,
            @RequestParam(required = false) UUID createdBy,
            @RequestParam(required = false) String transactionNo,
            @RequestParam(required = false) UUID sourceId,
            @ParameterObject @SortDefault(sort = "businessDate", direction = Sort.Direction.DESC) Sort sort) {
        TransactionFilter filter = new TransactionFilter(
                transactionType,
                businessDateFrom,
                businessDateTo,
                productId,
                locationId,
                equipmentId,
                createdBy,
                transactionNo,
                sourceId);
        List<List<Object>> rows = CsvExport.fetchAll(p -> queryService.lines(filter, p), sort).stream()
                .map(InventoryCsv::lineRow)
                .toList();
        return CsvExport.response("처리이력_품목별", LocalDate.now(clock), InventoryCsv.LINE_HEADER, rows);
    }

    /** 줄 번호 순서로 줄을 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<StockTransactionResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(queryService.transaction(id)));
    }

    /**
     * 원래 줄의 반대 수량 줄을 원래 업무 날짜로 만든다(유형 REVERSAL). 짝은 함께, 출고는 묶음 전체만 취소한다. 검사 순서와 오류는 {@link
     * ReversalService#reverse}. 201, {@code data} = 새 취소 묶음.
     */
    @PostMapping("/{id}/reversal")
    @PreAuthorize("hasAuthority('STOCK_OPERATE')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<StockTransactionResponse>> reverse(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @PathVariable UUID id,
            @Valid @RequestBody ReversalRequest request) {
        return (ResponseEntity<ApiResponse<StockTransactionResponse>>) idempotency.execute(
                key,
                user.id(),
                "inventory.reversal",
                new ReversalKey(id, request),
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(mapper.toResponse(queryService.transaction(reversalService.reverse(
                                id,
                                request.reason(),
                                request.lineIds(),
                                key.toString(),
                                user.permissions().contains("RECORD_CORRECT"),
                                user.permissions().contains("STOCK_ADJUST"),
                                user.id()))))));
    }

    /** 같은 중복 요청 키로 다른 묶음을 취소하지 않게 묶음 id까지 비교한다. */
    private record ReversalKey(UUID id, ReversalRequest request) {}
}
