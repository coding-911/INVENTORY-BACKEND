package kr.co.unipoint.asset.dashboard.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.dashboard.application.HomeView;
import org.mapstruct.Mapper;

/** 홈 집계 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface DashboardResponseMapper {

    HomeResponse toResponse(HomeView home);
}
