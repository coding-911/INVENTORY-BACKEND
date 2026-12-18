package kr.co.unipoint.asset.dashboard.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.dashboard.application.HomeView;
import kr.co.unipoint.asset.dashboard.application.ProjectProgressView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 홈 집계·프로젝트 진행표 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface DashboardResponseMapper {

    HomeResponse toResponse(HomeView home);

    ProjectProgressResponse toResponse(ProjectProgressView progress);

    @Mapping(target = "isStock", source = "stock")
    ProjectProgressResponse.ProgressProject toResponse(ProjectProgressView.ProgressProject project);
}
