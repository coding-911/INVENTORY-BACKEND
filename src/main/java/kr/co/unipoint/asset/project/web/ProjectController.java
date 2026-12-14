package kr.co.unipoint.asset.project.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.project.application.ProjectFilter;
import kr.co.unipoint.asset.project.application.ProjectService;
import kr.co.unipoint.asset.project.domain.ProjectFields;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeType;
import kr.co.unipoint.asset.project.web.request.ProjectCreateRequest;
import kr.co.unipoint.asset.project.web.request.ProjectUpdateRequest;
import kr.co.unipoint.asset.project.web.request.VersionRequest;
import kr.co.unipoint.asset.project.web.response.ProjectResponse;
import kr.co.unipoint.asset.project.web.response.ProjectResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 프로젝트 목록·상세·만들기·수정·삭제 (API 목록 "프로젝트 …"). 조회는 로그인한 누구나, 나머지는 {@code DOCUMENT_MANAGE}(권한 매트릭스 2절). */
@RestController
@RequestMapping("/api/v1/project")
class ProjectController {

    private final ProjectService projectService;
    private final ProjectResponseMapper mapper;

    ProjectController(ProjectService projectService, ProjectResponseMapper mapper) {
        this.projectService = projectService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 프로젝트는 나오지 않는다.
     *
     * @param keyword 프로젝트명·코드에 들어 있는 글자
     * @param customerId 고객사
     * @param partnerId 고객사가 이 거래처이거나 이 거래처의 문서가 있는 프로젝트
     * @param tradeType 이 구분의 문서(취소·삭제 제외)가 있는 프로젝트. 홈 화면 집계의 프로젝트 수와 같은 기준(#96)
     * @param status 상태, 여러 개 가능
     * @param includeStock 스탁 프로젝트를 넣을지. 기본 true
     * @param pageable 정렬할 수 있는 항목: projectCode, projectName, createdAt. 기본 createdAt 내림차순
     */
    @GetMapping
    ApiResponse<PageResponse<ProjectResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID partnerId,
            @RequestParam(required = false) TradeType tradeType,
            @RequestParam(required = false) List<ProjectStatus> status,
            @RequestParam(required = false) Boolean includeStock,
            @ParameterObject @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        ProjectFilter filter = new ProjectFilter(keyword, customerId, partnerId, tradeType, status, includeStock);
        return ApiResponse.ok(
                PageResponse.from(projectService.list(filter, pageable).map(mapper::toResponse)));
    }

    /** 코드 {@code P-연도-일련번호}는 서버가 붙인다. 고객사가 없거나 사용 중지면 400. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<ProjectResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody ProjectCreateRequest request) {
        ProjectFields fields = new ProjectFields(request.projectName(), request.customerId(), request.note());
        return ApiResponse.created(mapper.toResponse(projectService.create(fields, user.id())));
    }

    /** 문서 목록을 넣는다. 삭제된 프로젝트는 404. */
    @GetMapping("/{id}")
    ApiResponse<ProjectResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(projectService.get(id)));
    }

    /**
     * 스탁 프로젝트의 상태를 바꾸면 400 {@code PROJECT_STOCK_PROTECTED}(INV-65), 문서 조건이 안 맞으면 400 {@code
     * PROJECT_STATUS_BLOCKED}(INV-66).
     */
    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<ProjectResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ProjectUpdateRequest request) {
        ProjectFields fields = new ProjectFields(request.projectName(), request.customerId(), request.note());
        return ApiResponse.ok(
                mapper.toResponse(projectService.update(id, request.version(), fields, request.status(), user.id())));
    }

    /** 스탁 프로젝트는 400 {@code PROJECT_STOCK_PROTECTED}, 문서가 있으면(삭제된 문서 포함) 400 {@code PROJECT_HAS_DOCUMENTS}. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody VersionRequest request) {
        projectService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }
}
