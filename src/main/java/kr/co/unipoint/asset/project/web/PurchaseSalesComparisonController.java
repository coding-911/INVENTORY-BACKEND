package kr.co.unipoint.asset.project.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonService;
import kr.co.unipoint.asset.project.web.request.CopyLineRequest;
import kr.co.unipoint.asset.project.web.response.ProjectResponseMapper;
import kr.co.unipoint.asset.project.web.response.PurchaseSalesComparisonResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 프로젝트의 매입·매출 비교와 한쪽에만 있는 품목 복사 (API 목록 "매입·매출 비교", PRJ-04). 조회는 로그인한 누구나, 복사는 {@code DOCUMENT_MANAGE}.
 */
@RestController
@RequestMapping("/api/v1/project/{id}/purchase-sales-comparison")
class PurchaseSalesComparisonController {

    private final PurchaseSalesComparisonService comparisonService;
    private final ProjectResponseMapper mapper;

    PurchaseSalesComparisonController(PurchaseSalesComparisonService comparisonService, ProjectResponseMapper mapper) {
        this.comparisonService = comparisonService;
        this.mapper = mapper;
    }

    /**
     * 제품별 매입(매입·선발주)·매출 수량. 취소·삭제된 문서는 넣지 않고, 수량은 잔량 마감한 수량을 뺀 값이다. 없는 프로젝트면 404, 문서가 이 프로젝트의 그 쪽 문서가
     * 아니면 400.
     *
     * @param diffOnly true면 수량이 맞는 제품은 뺀다
     * @param purchaseDocumentId 주면 매입 쪽은 이 문서만
     * @param salesDocumentId 주면 매출 쪽은 이 문서만
     */
    @GetMapping
    ApiResponse<PurchaseSalesComparisonResponse> compare(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "false") boolean diffOnly,
            @RequestParam(required = false) UUID purchaseDocumentId,
            @RequestParam(required = false) UUID salesDocumentId) {
        return ApiResponse.ok(
                mapper.toResponse(comparisonService.compare(id, diffOnly, purchaseDocumentId, salesDocumentId)));
    }

    /**
     * 고른 품목을 반대쪽 문서(작성 중·확정) 하나에 새 품목으로 더하고 비교를 다시 돌려준다. 대상 문서에 같은 제품이 있으면 400 {@code
     * TRADE_LINE_DUPLICATE_PRODUCT}({@code details}에 그 품목) — 그 품목의 수량을 고친다. 같은 쪽·다른 프로젝트·취소 문서의 품목이면 400.
     */
    @PostMapping("/copy-line")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<PurchaseSalesComparisonResponse> copyLine(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody CopyLineRequest request) {
        return ApiResponse.ok(mapper.toResponse(comparisonService.copyLines(
                id, request.sourceLineIds(), request.targetDocumentId(), request.targetVersion(), user.id())));
    }
}
