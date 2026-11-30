package kr.co.unipoint.asset.user.web;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.user.internal.RoleService;
import kr.co.unipoint.asset.user.web.response.PermissionResponse;
import kr.co.unipoint.asset.user.web.response.RoleResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 역할 목록·하나, 권한 목록 (API 목록 "역할 목록", "역할 하나", "권한 목록"). 계정 화면의 역할 고르기와 역할 관리 화면(S-97)이 쓴다. 로그인한 누구나
 * 볼 수 있다(권한 매트릭스 1.5).
 */
@RestController
@RequestMapping("/api/v1/user")
class RoleController {

    private final RoleService roleService;

    RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping("/role")
    ApiResponse<List<RoleResponse>> roles() {
        return ApiResponse.ok(
                roleService.list().stream().map(RoleResponse::from).toList());
    }

    @GetMapping("/role/{id}")
    ApiResponse<RoleResponse> role(@PathVariable UUID id) {
        return ApiResponse.ok(RoleResponse.from(roleService.get(id)));
    }

    @GetMapping("/permission")
    ApiResponse<List<PermissionResponse>> permissions() {
        return ApiResponse.ok(
                roleService.permissions().stream().map(PermissionResponse::from).toList());
    }
}
