package kr.co.unipoint.asset.product.web;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.product.application.CategoryService;
import kr.co.unipoint.asset.product.web.request.CategoryCreateRequest;
import kr.co.unipoint.asset.product.web.request.CategoryUpdateRequest;
import kr.co.unipoint.asset.product.web.response.CategoryResponse;
import kr.co.unipoint.asset.product.web.response.CategoryResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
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

/** 품목군 목록·추가·수정·삭제 (API 목록 "품목군 …"). 목록은 로그인한 누구나, 나머지는 {@code MASTER_MANAGE} (권한 매트릭스 2절). */
@RestController
@RequestMapping("/api/v1/product/category")
class CategoryController {

    private final CategoryService categoryService;
    private final CategoryResponseMapper mapper;

    CategoryController(CategoryService categoryService, CategoryResponseMapper mapper) {
        this.categoryService = categoryService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 품목군은 나오지 않는다. 고르는 칸은 {@code isActive=true}와 {@code keyword}로 서버에서 찾는다.
     *
     * @param keyword 코드·이름에 들어 있는 글자(대소문자 무시)
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: sortOrder, code, name. 기본 sortOrder 오름차순(같으면 코드 순)
     */
    @GetMapping
    ApiResponse<PageResponse<CategoryResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault({"sortOrder", "code"}) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(
                categoryService.list(keyword, isActive, pageable).map(mapper::toResponse)));
    }

    /** 품목군 한 건(주소의 품목군 id를 이름으로 보일 때). 삭제된 품목군은 404 {@code NOT_FOUND}. */
    @GetMapping("/{id}")
    ApiResponse<CategoryResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(categoryService.get(id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<CategoryResponse> add(@Valid @RequestBody CategoryCreateRequest request) {
        return ApiResponse.created(
                mapper.toResponse(categoryService.add(request.code(), request.name(), request.sortOrder())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<CategoryResponse> update(@PathVariable UUID id, @Valid @RequestBody CategoryUpdateRequest request) {
        return ApiResponse.ok(mapper.toResponse(
                categoryService.update(id, request.code(), request.name(), request.sortOrder(), request.isActive())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('MASTER_MANAGE')")
    ApiResponse<Void> delete(@AuthenticationPrincipal LoginUser user, @PathVariable UUID id) {
        categoryService.delete(id, user.id());
        return ApiResponse.ok(null);
    }
}
