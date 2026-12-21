package kr.co.unipoint.asset.cost.web;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.cost.application.CostChangeFilter;
import kr.co.unipoint.asset.cost.application.CostChangeService;
import kr.co.unipoint.asset.cost.web.response.CostChangeResponse;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 금액 변경 이력 (API 목록 "금액 변경 이력", #91·INV-83). {@code COST_VIEW}. 통합 변경 이력(S-94)에는 섞지 않는다. */
@RestController
@RequestMapping("/api/v1/cost/change")
class CostChangeController {

    private final CostChangeService service;
    private final CostResponseMapper mapper;

    CostChangeController(CostChangeService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * 단가·부대비용·대여료·초기 재고 단가·발주 없이 입고 단가가 바뀐 기록. 한 번에 한 대상을 바꾼 항목들이 한 건이다. 바꾼 시각이 늦은 것부터.
     *
     * @param targetType {@code LINE_PRICE}·{@code EXTRA_COST}·{@code LOAN_FEE}·{@code OPENING_COST}·{@code
     *     UNPLANNED_RECEIPT_COST}
     * @param tradeDocumentId 그 문서 품목의 단가와 그 문서에 연결한 부대비용
     * @param projectId 그 프로젝트 문서 품목의 단가, 그 프로젝트의 부대비용, 그 프로젝트를 가리키는 대차의 대여료
     * @param changedFrom 바꾼 날 부터(한국 시간, 포함)
     * @param changedTo 바꾼 날 까지(포함)
     * @param pageable 정렬은 받지 않는다
     */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<PageResponse<CostChangeResponse>> list(
            @RequestParam(required = false) CostTargetType targetType,
            @RequestParam(required = false) UUID targetId,
            @RequestParam(required = false) UUID tradeDocumentId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID changedBy,
            @RequestParam(required = false) LocalDate changedFrom,
            @RequestParam(required = false) LocalDate changedTo,
            @ParameterObject Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(service.list(
                        new CostChangeFilter(
                                targetType == null ? null : targetType.name(),
                                targetId,
                                tradeDocumentId,
                                projectId,
                                changedBy,
                                changedFrom,
                                changedTo),
                        pageable)
                .map(mapper::toResponse)));
    }

    /** 금액 변경 이력의 대상 종류. */
    enum CostTargetType {
        LINE_PRICE,
        EXTRA_COST,
        LOAN_FEE,
        OPENING_COST,
        UNPLANNED_RECEIPT_COST
    }
}
