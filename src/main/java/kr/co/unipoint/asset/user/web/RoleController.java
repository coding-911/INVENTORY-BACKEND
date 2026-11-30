package kr.co.unipoint.asset.user.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.user.internal.LoginUser;
import kr.co.unipoint.asset.user.internal.RoleService;
import kr.co.unipoint.asset.user.web.request.RoleCreateRequest;
import kr.co.unipoint.asset.user.web.request.RoleDeleteRequest;
import kr.co.unipoint.asset.user.web.request.RoleUpdateRequest;
import kr.co.unipoint.asset.user.web.response.PermissionResponse;
import kr.co.unipoint.asset.user.web.response.RoleResponse;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 역할 목록·하나·만들기·수정·삭제, 권한 목록 (API 목록 "역할 …", "권한 목록"). 계정 화면의 역할 고르기와 역할 관리 화면(S-97)이 쓴다. 조회는 로그인한
 * 누구나, 바꾸기는 {@code USER_MANAGE}(권한 매트릭스 1.5).
 */
@RestController
@RequestMapping("/api/v1/user")
class RoleController {

    private final RoleService roleService;

    RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping("/role")
    ApiResponse<List<RoleResponse>> list() {
        return ApiResponse.ok(
                roleService.list().stream().map(RoleResponse::from).toList());
    }

    @GetMapping("/role/{id}")
    ApiResponse<RoleResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(RoleResponse.from(roleService.get(id)));
    }

    @PostMapping("/role")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    ApiResponse<RoleResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody RoleCreateRequest request) {
        return ApiResponse.created(RoleResponse.from(roleService.create(
                request.code(), request.name(), request.description(), request.permissions(), user.id())));
    }

    @PatchMapping("/role/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    ApiResponse<RoleResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody RoleUpdateRequest request) {
        return ApiResponse.ok(RoleResponse.from(roleService.update(
                id, request.version(), request.name(), request.description(), request.permissions(), user.id())));
    }

    @DeleteMapping("/role/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody RoleDeleteRequest request) {
        roleService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    @GetMapping("/permission")
    ApiResponse<List<PermissionResponse>> permissions() {
        return ApiResponse.ok(
                roleService.permissions().stream().map(PermissionResponse::from).toList());
    }
}
