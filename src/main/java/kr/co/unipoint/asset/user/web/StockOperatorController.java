package kr.co.unipoint.asset.user.web;

import java.util.List;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.user.application.UserOptionQueries;
import kr.co.unipoint.asset.user.web.response.UserOptionResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 담당자 목록 (API 목록 "재고 담당자 목록"). {@code STOCK_OPERATE}가 있는 사용 중인 계정, 이름순. 실사 담당자를 고르거나 실사 목록을 담당자로
 * 찾을 때 쓴다. 로그인한 사람 모두.
 */
@RestController
@RequestMapping("/api/v1/user/stock-operator")
class StockOperatorController {

    private final UserOptionQueries options;

    StockOperatorController(UserOptionQueries options) {
        this.options = options;
    }

    @GetMapping
    ApiResponse<List<UserOptionResponse>> list() {
        return ApiResponse.ok(options.stockOperators().stream()
                .map(a -> new UserOptionResponse(a.id(), a.name()))
                .toList());
    }
}
