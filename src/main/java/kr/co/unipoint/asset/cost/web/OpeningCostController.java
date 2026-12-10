package kr.co.unipoint.asset.cost.web;

import jakarta.validation.Valid;
import java.util.List;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.cost.application.OpeningCostChange;
import kr.co.unipoint.asset.cost.application.OpeningCostFilter;
import kr.co.unipoint.asset.cost.application.OpeningCostService;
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
 * 초기 재고 단가 (API 목록 "초기 재고 단가 넣기·고치기·비우기", "초기 재고 단가 목록", #81). 보기는 {@code COST_VIEW}, 바꾸기는 {@code STOCK_ADJUST}
 * 그리고 {@code COST_EDIT} (INV-74).
 */
@RestController
@RequestMapping("/api/v1/cost/opening-cost")
class OpeningCostController {

    private final OpeningCostService service;
    private final CostResponseMapper mapper;

    OpeningCostController(OpeningCostService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * 단가를 넣을 수 있는 초기 재고 원장 행(자사 소유, 취소되지 않음)과 그 단가. 기준일·처리 번호·줄 번호 순.
     *
     * @param keyword Item Code·제품명·시리얼에 들어간 글자
     * @param missing true면 단가가 없는 행만
     * @param pageable 정렬은 받지 않는다
     */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<PageResponse<OpeningCostResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean missing,
            @ParameterObject Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(
                service.list(new OpeningCostFilter(keyword, missing), pageable).map(mapper::toResponse)));
    }

    /**
     * 보낸 원장 행의 단가를 넣거나 고치거나 비운다({@link OpeningCostService#change}). 귀속월이 마감된 단가는 바꾸거나 비울 수 없다(400 {@code
     * PERIOD_CLOSED}). 보낸 행을 돌려준다.
     */
    @PatchMapping
    @PreAuthorize("hasAuthority('STOCK_ADJUST') and hasAuthority('COST_EDIT')")
    ApiResponse<List<OpeningCostResponse>> change(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody OpeningCostRequest request) {
        return ApiResponse.ok(mapper.toOpeningResponses(service.change(
                request.lines().stream()
                        .map(line -> new OpeningCostChange(
                                line.ledgerEntryId(),
                                line.unitCost(),
                                line.currency(),
                                line.exchangeRate(),
                                line.exchangeRateDate(),
                                line.note(),
                                line.attributionBasis(),
                                line.attributionDate(),
                                line.version()))
                        .toList(),
                request.reason(),
                user.id())));
    }
}
