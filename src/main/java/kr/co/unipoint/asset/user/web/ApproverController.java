package kr.co.unipoint.asset.user.web;

import java.util.List;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.user.application.UserOptionQueries;
import kr.co.unipoint.asset.user.web.response.UserOptionResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 승인자 목록 (API 목록 "승인자 목록"). 승인·확인 요청을 만드는 화면(발주 없이 입고, 장비 시리얼 수정, 실사 제출)이 승인자를 고를 때 쓴다. 로그인한 사람
 * 모두. 본인도 들어 있다(본인 지정 허용).
 */
@RestController
@RequestMapping("/api/v1/user/approver")
class ApproverController {

    private final UserOptionQueries options;

    ApproverController(UserOptionQueries options) {
        this.options = options;
    }

    @GetMapping
    ApiResponse<List<UserOptionResponse>> list() {
        return ApiResponse.ok(options.approvers().stream()
                .map(a -> new UserOptionResponse(a.id(), a.name()))
                .toList());
    }
}
