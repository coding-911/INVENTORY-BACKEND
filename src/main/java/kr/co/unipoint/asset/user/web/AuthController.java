package kr.co.unipoint.asset.user.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.user.api.LoginUser;
import kr.co.unipoint.asset.user.application.LoginService;
import kr.co.unipoint.asset.user.application.LoginService.LoginResult;
import kr.co.unipoint.asset.user.application.UserService;
import kr.co.unipoint.asset.user.web.request.ChangePasswordRequest;
import kr.co.unipoint.asset.user.web.request.LoginRequest;
import kr.co.unipoint.asset.user.web.request.WithdrawRequest;
import kr.co.unipoint.asset.user.web.response.MeResponse;
import kr.co.unipoint.asset.user.web.response.MeResponseMapper;
import kr.co.unipoint.asset.user.web.security.LoginSessionStarter;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인·로그아웃, 내 정보, 본인 비밀번호 변경, 회원 탈퇴 (API 목록 "로그인·로그아웃", "내 정보", "본인 비밀번호 변경", "회원 탈퇴"). 로그아웃은 스프링 시큐리티가 처리한다({@link #logout()}).
 */
@RestController
@RequestMapping("/api/v1/user")
class AuthController {

    private final LoginService loginService;
    private final UserService userService;
    private final LoginSessionStarter sessions;
    private final MeResponseMapper mapper;

    AuthController(
            LoginService loginService, UserService userService, LoginSessionStarter sessions, MeResponseMapper mapper) {
        this.loginService = loginService;
        this.userService = userService;
        this.sessions = sessions;
        this.mapper = mapper;
    }

    /** 성공하면 세션 쿠키를 주고 내 정보를 돌려준다. 실패는 401 {@code LOGIN_FAILED}. */
    @PostMapping("/login")
    ApiResponse<MeResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        LoginResult result = loginService.login(request.loginId(), request.password());
        sessions.start(result.user(), httpRequest, httpResponse);
        return ApiResponse.ok(mapper.toResponse(result.profile()));
    }

    /**
     * 로그아웃. 실제로는 보안 필터({@code SecurityConfig}의 logout)가 이 경로를 먼저 받아 세션을 끝내고 200 {@code OK}를 주므로 이 메서드는 불리지
     * 않는다. 다른 API와 같이 API 문서(openapi.json)에 나오게 하려고 둔다(ADR-18: 프론트는 이 문서로만 API 타입을 만든다). 로그인하지 않았어도 200이다.
     * 동작은 AuthApiTest가 확인한다.
     */
    @PostMapping("/logout")
    ApiResponse<Void> logout() {
        throw new IllegalStateException("로그아웃은 보안 필터가 처리한다. SecurityConfig의 logout 설정을 확인한다");
    }

    @GetMapping("/me")
    ApiResponse<MeResponse> me(@AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(mapper.toResponse(loginService.me(user.id())));
    }

    /**
     * 본인 비밀번호 변경. 바꾸면 이 사용자의 모든 세션이 끊기므로(INV-80) 이 세션도 여기서 끝내고, 프론트는 새 비밀번호로 다시 로그인한다. 지금 비밀번호가
     * 틀리면 400 {@code PASSWORD_MISMATCH}이고 세션은 그대로다.
     */
    @PostMapping("/me/password")
    ApiResponse<Void> changePassword(
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest) {
        loginService.changePassword(user.id(), request.currentPassword(), request.newPassword());
        endSession(httpRequest);
        return ApiResponse.ok(null);
    }

    /** 회원 탈퇴. 권한 없이 본인만. 이 세션도 여기서 끝낸다. 비밀번호가 틀리면 400 {@code PASSWORD_MISMATCH}이고 세션은 그대로다. */
    @DeleteMapping("/me")
    ApiResponse<Void> withdraw(
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody WithdrawRequest request,
            HttpServletRequest httpRequest) {
        userService.withdraw(user.id(), request.password());
        endSession(httpRequest);
        return ApiResponse.ok(null);
    }

    private static void endSession(HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }
}
