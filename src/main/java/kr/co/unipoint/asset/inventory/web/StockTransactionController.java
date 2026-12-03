package kr.co.unipoint.asset.inventory.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.inventory.application.StockQueryService;
import kr.co.unipoint.asset.inventory.application.TransactionFilter;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.inventory.web.response.InventoryResponseMapper;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionLineResponse;
import kr.co.unipoint.asset.inventory.web.response.StockTransactionResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 처리 묶음 목록·상세, 처리 줄 목록 (API 목록 "처리 묶음 목록 (처리 이력)", "처리 묶음 상세 (줄 포함)", "처리 줄 목록"). 로그인한 누구나. */
@RestController
@RequestMapping("/api/v1/inventory/stock-transaction")
class StockTransactionController {

    private final StockQueryService queryService;
    private final InventoryResponseMapper mapper;

    StockTransactionController(StockQueryService queryService, InventoryResponseMapper mapper) {
        this.queryService = queryService;
        this.mapper = mapper;
    }

    /**
     * 줄({@code lines}) 없이 묶음만 준다. 제품·위치·장비 조건은 그 줄이 하나라도 있는 묶음이다.
     *
     * @param transactionType 여러 개 가능
     * @param transactionNo 처리 번호에 들어 있는 글자
     * @param pageable 정렬할 수 있는 항목: businessDate, transactionNo, createdAt. 기본 businessDate 내림차순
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
            @ParameterObject @SortDefault(sort = "businessDate", direction = Sort.Direction.DESC) Pageable pageable) {
        TransactionFilter filter = new TransactionFilter(
                transactionType,
                businessDateFrom,
                businessDateTo,
                productId,
                locationId,
                equipmentId,
                createdBy,
                transactionNo);
        return ApiResponse.ok(
                PageResponse.from(queryService.transactions(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 처리 줄 목록(품목별 보기). 줄마다 한 행이고 묶음 번호·유형·날짜를 함께 준다. 조건은 묶음 목록과 같고, 제품·위치·장비 조건은 그 줄 자체에 건다.
     *
     * @param pageable 정렬할 수 있는 항목: businessDate, transactionNo, itemCode, createdAt. 기본 businessDate 내림차순. 같으면 묶음·줄 번호 순서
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
            @ParameterObject @SortDefault(sort = "businessDate", direction = Sort.Direction.DESC) Pageable pageable) {
        TransactionFilter filter = new TransactionFilter(
                transactionType,
                businessDateFrom,
                businessDateTo,
                productId,
                locationId,
                equipmentId,
                createdBy,
                transactionNo);
        return ApiResponse.ok(
                PageResponse.from(queryService.lines(filter, pageable).map(mapper::toResponse)));
    }

    /** 줄 번호 순서로 줄을 넣는다. 없으면 404. */
    @GetMapping("/{id}")
    ApiResponse<StockTransactionResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(queryService.transaction(id)));
    }
}
