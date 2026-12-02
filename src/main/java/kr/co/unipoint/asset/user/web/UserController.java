package kr.co.unipoint.asset.user.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import kr.co.unipoint.asset.user.application.UserFilter;
import kr.co.unipoint.asset.user.application.UserService;
import kr.co.unipoint.asset.user.web.request.PasswordResetRequest;
import kr.co.unipoint.asset.user.web.request.UserCreateRequest;
import kr.co.unipoint.asset.user.web.request.UserDeleteRequest;
import kr.co.unipoint.asset.user.web.request.UserUpdateRequest;
import kr.co.unipoint.asset.user.web.response.UserResponse;
import kr.co.unipoint.asset.user.web.response.UserResponseMapper;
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

/** 사용자 목록·하나, 계정 만들기·수정·삭제, 비밀번호 초기화 (API 목록 "사용자 목록", "사용자 하나", "계정 만들기", "계정 수정", "계정 삭제", "비밀번호 초기화"). 계정 관리 화면이 쓴다. {@code USER_MANAGE}만(권한 매트릭스 1.5). */
@RestController
@RequestMapping("/api/v1/user")
@PreAuthorize("hasAuthority('USER_MANAGE')")
class UserController {

    private final UserService userService;
    private final UserResponseMapper mapper;

    UserController(UserService userService, UserResponseMapper mapper) {
        this.userService = userService;
        this.mapper = mapper;
    }

    /**
     * @param keyword 로그인 ID·이름에 들어 있는 글자
     * @param role 역할 코드, 여러 개 가능
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: loginId, name, lastLoginAt, createdAt. 기본 loginId 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<UserResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) List<String> role,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault("loginId") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(userService
                .list(new UserFilter(keyword, role, isActive), pageable)
                .map(mapper::toResponse)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<UserResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody UserCreateRequest request) {
        return ApiResponse.created(mapper.toResponse(userService.create(
                request.loginId(), request.name(), request.email(), request.password(), request.roleId(), user.id())));
    }

    @GetMapping("/{id}")
    ApiResponse<UserResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(userService.get(id)));
    }

    @PatchMapping("/{id}")
    ApiResponse<UserResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody UserUpdateRequest request) {
        return ApiResponse.ok(mapper.toResponse(userService.update(
                id,
                request.version(),
                request.name(),
                request.email(),
                request.roleId(),
                request.isActive(),
                user.id())));
    }

    @PostMapping("/{id}/password-reset")
    ApiResponse<Void> resetPassword(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody PasswordResetRequest request) {
        userService.resetPassword(id, request.newPassword(), user.id());
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{id}")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody UserDeleteRequest request) {
        userService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }
}
