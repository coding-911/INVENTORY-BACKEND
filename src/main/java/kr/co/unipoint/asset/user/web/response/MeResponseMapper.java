package kr.co.unipoint.asset.user.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.user.application.LoginService.UserProfile;
import org.mapstruct.Mapper;

/** 내 정보 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface MeResponseMapper {

    MeResponse toResponse(UserProfile profile);
}
