package kr.co.unipoint.asset.cost.web;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.IdempotencyExecutor;
import kr.co.unipoint.asset.cost.application.ExtraCostFilter;
import kr.co.unipoint.asset.cost.application.ExtraCostQueries.ExtraCostPage;
import kr.co.unipoint.asset.cost.application.ExtraCostService;
import kr.co.unipoint.asset.cost.domain.ExtraCostType;
import kr.co.unipoint.asset.cost.web.request.ExtraCostRequest;
import kr.co.unipoint.asset.cost.web.request.ExtraCostUpdateRequest;
import kr.co.unipoint.asset.cost.web.request.VersionReasonRequest;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.ExtraCostListResponse;
import kr.co.unipoint.asset.cost.web.response.ExtraCostResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * 부대비용 (API 목록 "부대비용 목록·넣기·상세·고치기·삭제", #91·#103). 보기는 {@code COST_VIEW}, 넣기·고치기·삭제는 {@code DOCUMENT_MANAGE}
 * 그리고 {@code COST_EDIT}. 넣기는 {@code Idempotency-Key}가 필수다(고치기·삭제는 version이 겹침을 막는다).
 */
@RestController
@RequestMapping("/api/v1/cost/extra-cost")
class ExtraCostController {

    private final ExtraCostService service;
    private final CostResponseMapper mapper;
    private final IdempotencyExecutor idempotency;

    ExtraCostController(ExtraCostService service, CostResponseMapper mapper, IdempotencyExecutor idempotency) {
        this.service = service;
        this.mapper = mapper;
        this.idempotency = idempotency;
    }

    /**
     * 삭제되지 않은 부대비용. 비용 발생일이 늦은 것부터. {@code totalKrw}는 조건에 맞는 비용 전체의 원화 합계다.
     *
     * @param loanDocumentId 그 대차 문서에 연결한 비용(차입 대여료 합계 확인용)
     * @param pageable 정렬은 받지 않는다
     */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<ExtraCostListResponse> list(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) ExtraCostType costType,
            @RequestParam(required = false) UUID loanDocumentId,
            @RequestParam(required = false) UUID tradeDocumentId,
            @RequestParam(required = false) LocalDate costDateFrom,
            @RequestParam(required = false) LocalDate costDateTo,
            @ParameterObject Pageable pageable) {
        ExtraCostPage result = service.list(
                new ExtraCostFilter(projectId, costType, loanDocumentId, tradeDocumentId, costDateFrom, costDateTo),
                pageable);
        return ApiResponse.ok(new ExtraCostListResponse(
                result.page().getContent().stream().map(mapper::toResponse).toList(),
                result.page().getNumber() + 1,
                result.page().getSize(),
                result.page().getTotalElements(),
                mapper.amount(result.totalKrw())));
    }

    /** 삭제된 비용은 404. */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<ExtraCostResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(service.get(id)));
    }

    /**
     * 넣는다({@link ExtraCostService#create}). 대여료는 빌려 온(차입) 대차 문서가 있어야 하고(400 {@code RENTAL_LOAN_REQUIRED}), 귀속월이
     * 마감됐으면 400 {@code PERIOD_CLOSED}.
     */
    @PostMapping
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE') and hasAuthority('COST_EDIT')")
    @SuppressWarnings("unchecked")
    ResponseEntity<ApiResponse<ExtraCostResponse>> create(
            @AuthenticationPrincipal LoginUser user,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody ExtraCostRequest request) {
        return (ResponseEntity<ApiResponse<ExtraCostResponse>>) idempotency.execute(
                key,
                user.id(),
                "extraCost.create",
                request,
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(ApiResponse.created(
                                mapper.toResponse(service.create(request.projectId(), request.toInput(), user.id())))));
    }

    /** 값 전체를 바꾼다({@link ExtraCostService#update}). 바뀐 것이 있으면 사유가 필요하다. */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE') and hasAuthority('COST_EDIT')")
    ApiResponse<ExtraCostResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ExtraCostUpdateRequest request) {
        return ApiResponse.ok(mapper.toResponse(
                service.update(id, request.toInput(), request.version(), request.reason(), user.id())));
    }

    /** 사유와 함께 소프트 삭제한다(#92). 되돌리지 않는다(API 명세서 1.9). */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE') and hasAuthority('COST_EDIT')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody VersionReasonRequest request) {
        service.delete(id, request.version(), request.reason(), user.id());
        return ApiResponse.ok(null);
    }
}
