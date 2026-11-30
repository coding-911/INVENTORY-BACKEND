package kr.co.unipoint.asset.user.web.response;

import kr.co.unipoint.asset.user.internal.RoleService.PermissionView;

/** 응답 객체 {@code Permission} (API 명세서 3절). */
public record PermissionResponse(String code, String name, String description) {

    public static PermissionResponse from(PermissionView permission) {
        return new PermissionResponse(permission.code(), permission.name(), permission.description());
    }
}
