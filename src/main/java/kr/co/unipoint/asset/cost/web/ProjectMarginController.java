package kr.co.unipoint.asset.cost.web;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.cost.application.ProjectMarginService;
import kr.co.unipoint.asset.cost.web.response.CostResponseMapper;
import kr.co.unipoint.asset.cost.web.response.ProjectMarginResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 프로젝트 금액·마진 (API 목록 "프로젝트 금액·마진", 재고 원장 처리 규칙 14절, #79·#80). {@code COST_VIEW}. */
@RestController
@RequestMapping("/api/v1/cost/project/{projectId}/margin")
class ProjectMarginController {

    private final ProjectMarginService service;
    private final CostResponseMapper mapper;

    ProjectMarginController(ProjectMarginService service, CostResponseMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /** 예정·실제 매출·원가·마진과 제품별 내역, 원가를 모르는 것의 경고. 볼 때마다 계산한다. 없거나 삭제된 프로젝트면 404. */
    @GetMapping
    @PreAuthorize("hasAuthority('COST_VIEW')")
    ApiResponse<ProjectMarginResponse> get(@PathVariable UUID projectId) {
        return ApiResponse.ok(mapper.toResponse(service.margin(projectId)));
    }
}
