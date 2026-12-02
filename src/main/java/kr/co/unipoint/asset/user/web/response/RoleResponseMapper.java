package kr.co.unipoint.asset.user.web.response;

import java.util.List;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.user.application.PermissionView;
import kr.co.unipoint.asset.user.application.RoleView;
import org.mapstruct.Mapper;

/** 역할·권한 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface RoleResponseMapper {

    RoleResponse toResponse(RoleView role);

    List<RoleResponse> toResponses(List<RoleView> roles);

    List<PermissionResponse> toPermissionResponses(List<PermissionView> permissions);
}
