package kr.co.unipoint.asset.cost.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.cost.application.OpeningCostFilter;
import kr.co.unipoint.asset.cost.application.OpeningCostService;
import kr.co.unipoint.asset.cost.domain.OpeningCostKind;
import kr.co.unipoint.asset.cost.web.request.OpeningCostRequest;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.OpeningCostResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 발주 없이 입고한 재고의 단가 (API 목록 "발주 없이 입고 단가 목록"·"발주 없이 입고 단가 넣기·고치기·비우기", CO4). 발주가 없어 거래 품목 단가를 쓸 수 없으므로
 * 초기 재고 단가처럼 입고 원장 행에 넣는다. 보기는 {@code COST_VIEW}, 바꾸기는 {@code STOCK_OPERATE} 그리고 {@code COST_EDIT}.
 */
@RestController
@RequestMapping("/api/v1/cost/unplanned-receipt-cost")
class UnplannedReceiptCostController {

    private final OpeningCostService service;
    private final CostResponseMapper mapper;

    UnplannedReceiptCostController(OpeningCostService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * 단가를 넣을 수 있는 발주 없이 입고 원장 행(확정, 자사 소유, 취소되지 않음)과 그 단가. 입고일·처리 번호·줄 번호 순.
     *
     * @param keyword Item Code·제품명·시리얼에 들어간 글자
     * @param missing true면 단가가 없는 행만
     * @param transactionId 이 처리 묶음의 행만
     * @param pageable 정렬은 받지 않는다
     */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<PageResponse<OpeningCostResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean missing,
            @RequestParam(required = false) UUID transactionId,
            @ParameterObject Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(service.list(
                        OpeningCostKind.UNPLANNED_RECEIPT,
                        new OpeningCostFilter(keyword, missing, transactionId),
                        pageable)
                .map(mapper::toResponse)));
    }

    /**
     * 보낸 원장 행의 단가를 넣거나 고치거나 비운다({@link OpeningCostService#change}). 귀속일은 입고일이고, 그 달이 마감됐으면 바꾸거나 비울 수 없다(400
     * {@code PERIOD_CLOSED}, 비어 있는 단가를 처음 넣는 것은 된다). 보낸 행을 돌려준다.
     */
    @PatchMapping
    @PreAuthorize("hasAuthority('STOCK_OPERATE') and hasAuthority('COST_EDIT')")
    ApiResponse<List<OpeningCostResponse>> change(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody OpeningCostRequest request) {
        return ApiResponse.ok(mapper.toOpeningResponses(
                service.change(OpeningCostKind.UNPLANNED_RECEIPT, request.changes(), request.reason(), user.id())));
    }
}
