package kr.co.unipoint.asset.admin.web;

import kr.co.unipoint.asset.admin.api.IntegrityChecks.RunResult;
import kr.co.unipoint.asset.admin.application.IntegrityCheckService;
import kr.co.unipoint.asset.admin.application.IntegrityResultFilter;
import kr.co.unipoint.asset.admin.domain.IntegrityCheck;
import kr.co.unipoint.asset.admin.web.response.AdminResponseMapper;
import kr.co.unipoint.asset.admin.web.response.IntegrityResultResponse;
import kr.co.unipoint.asset.admin.web.response.IntegrityRunResponse;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 정합성 점검 (API 목록 "정합성 점검 결과 목록", "정합성 점검 지금 실행", INV-78, 가이드 O5). {@code AUDIT_VIEW}. */
@RestController
@RequestMapping("/api/v1/admin/integrity-check")
@PreAuthorize("hasAuthority('AUDIT_VIEW')")
class IntegrityCheckController {

    private final IntegrityCheckService service;
    private final AdminResponseMapper mapper;

    IntegrityCheckController(IntegrityCheckService service, AdminResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /**
     * 결과는 손으로 닫지 않는다. 다음 점검에서 더 이상 걸리지 않으면 {@code resolvedAt}이 채워진다.
     *
     * @param openOnly 기본 true(해결되지 않은 것만)
     * @param checkCode 점검 항목
     * @param targetType 대상 유형. 예: {@code STOCK_KEY}
     * @param pageable 정렬은 받지 않는다(마지막 발견 시각 내림차순 고정)
     */
    @GetMapping
    ApiResponse<PageResponse<IntegrityResultResponse>> list(
            @RequestParam(required = false) Boolean openOnly,
            @RequestParam(required = false) IntegrityCheck checkCode,
            @RequestParam(required = false) String targetType,
            @ParameterObject Pageable pageable) {
        IntegrityResultFilter filter = new IntegrityResultFilter(
                !Boolean.FALSE.equals(openOnly),
                checkCode,
                targetType == null || targetType.isBlank() ? null : targetType.strip());
        return ApiResponse.ok(PageResponse.from(service.list(filter, pageable).map(mapper::toResponse)));
    }

    /**
     * 매일 새벽 점검과 같은 점검(C1~C16)을 지금 돌린다. 바로잡은 뒤 마감 전에 쓴다. 이미 돌고 있으면 끝날 때까지 기다린다. 새로 걸린 것이 있으면 {@code AUDIT_VIEW}
     * 권한자마다 {@code INTEGRITY_ALERT} 알림. 다시 보내도 결과가 같으므로 중복 요청 키는 받지 않는다.
     */
    @PostMapping("/run")
    ApiResponse<IntegrityRunResponse> run() {
        RunResult result = service.run();
        return ApiResponse.ok(new IntegrityRunResponse(result.openCount(), result.newCount(), result.resolvedCount()));
    }
}
