package kr.co.unipoint.asset.dashboard.web;

import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.dashboard.application.HomeQueries;
import kr.co.unipoint.asset.dashboard.web.response.DashboardResponseMapper;
import kr.co.unipoint.asset.dashboard.web.response.HomeResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 홈 화면 집계 (API 목록 "홈 화면 집계", #76·#96). 로그인한 누구나. 금액은 없다. */
@RestController
@RequestMapping("/api/v1/dashboard")
class DashboardController {

    private final HomeQueries queries;
    private final DashboardResponseMapper mapper;

    DashboardController(HomeQueries queries, DashboardResponseMapper mapper) {
        this.queries = queries;
        this.mapper = mapper;
    }

    /**
     * 진행 중 프로젝트 수(매입·매출·선발주, 스탁 제외)와 품목군별 창고 재고·배정 가능 수량. 승인·확인 대기 수는 여기에 없다(홈은 승인·확인 대기함 목록의
     * {@code totalCount}를 쓴다).
     */
    @GetMapping("/home")
    ApiResponse<HomeResponse> home() {
        return ApiResponse.ok(mapper.toResponse(queries.home()));
    }
}
