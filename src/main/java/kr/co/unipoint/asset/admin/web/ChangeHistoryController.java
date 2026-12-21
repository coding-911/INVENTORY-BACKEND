package kr.co.unipoint.asset.admin.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.application.ChangeHistoryFilter;
import kr.co.unipoint.asset.admin.application.ChangeHistoryQueries;
import kr.co.unipoint.asset.admin.application.ChangeTargetType;
import kr.co.unipoint.asset.admin.web.response.AdminResponseMapper;
import kr.co.unipoint.asset.admin.web.response.ChangeHistoryResponse;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 변경 이력 조회 (통합) (API 목록 "변경 이력 조회 (통합)", INV-53, 가이드 O4). {@code AUDIT_VIEW}. 이력은 고치거나 지울 수 없다. */
@RestController
@RequestMapping("/api/v1/admin/change-history")
@PreAuthorize("hasAuthority('AUDIT_VIEW')")
class ChangeHistoryController {

    private final ChangeHistoryQueries queries;
    private final AdminResponseMapper mapper;

    ChangeHistoryController(ChangeHistoryQueries queries, AdminResponseMapper mapper) {
        this.queries = queries;
        this.mapper = mapper;
    }

    /**
     * 거래 문서·대차·제품·장비·보증·배정·마감에서 사람이 바꾼 기록을 바꾼 시각이 늦은 것부터 본다. 재고 처리에 딸린 이력은 처리 이력에서, 금액 변경은 금액 변경 이력에서 본다.
     *
     * @param targetType 대상 종류(여러 개). 비우면 모두
     * @param targetId 대상 id. 장비·보증은 장비 id
     * @param projectId 그 프로젝트의 거래 문서·대차 문서·배정의 변경만(프로젝트 상세의 변경 이력)
     * @param keyword 대상 이름(문서 번호·대차 번호·Item Code·제품명·시리얼·달)에 들어간 글자
     * @param changedBy 바꾼 사람
     * @param changedFrom 바꾼 날(서울 기준)부터
     * @param changedTo 바꾼 날까지(그날 포함)
     * @param pageable 정렬은 받지 않는다(바꾼 시각 내림차순 고정)
     */
    @GetMapping
    ApiResponse<PageResponse<ChangeHistoryResponse>> list(
            @RequestParam(required = false) List<ChangeTargetType> targetType,
            @RequestParam(required = false) UUID targetId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UUID changedBy,
            @RequestParam(required = false) LocalDate changedFrom,
            @RequestParam(required = false) LocalDate changedTo,
            @ParameterObject Pageable pageable) {
        ChangeHistoryFilter filter = new ChangeHistoryFilter(
                targetType,
                targetId,
                projectId,
                keyword == null || keyword.isBlank() ? null : keyword.strip(),
                changedBy,
                changedFrom,
                changedTo);
        return ApiResponse.ok(
                PageResponse.from(queries.findPage(filter, pageable).map(mapper::toResponse)));
    }
}
