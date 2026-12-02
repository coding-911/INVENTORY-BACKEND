package kr.co.unipoint.asset.user.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.user.application.UserView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 계정 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface UserResponseMapper {

    @Mapping(target = "isActive", source = "active")
    UserResponse toResponse(UserView user);
}
