package kr.co.unipoint.asset.user.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.user.api.LoginUser;
import kr.co.unipoint.asset.user.domain.LoginAccount;
import kr.co.unipoint.asset.user.domain.LoginAccounts;
import kr.co.unipoint.asset.user.domain.RoleRef;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 아이디·비밀번호 확인, 세션 확인, 내 정보, 본인 비밀번호 변경 (API 목록 "로그인·로그아웃", "내 정보", "본인 비밀번호 변경"). */
@Service
public class LoginService {

    /**
     * 새로 해시하는 비밀번호의 최대 바이트(UTF-8). 비밀번호 규칙이 아니라 기술 한도다: BCrypt는 72바이트까지만 다루고, Spring Security는 더 긴
     * 값을 해시하면 예외를 던진다(그대로 두면 500). 비교할 때는 예외 없이 앞 72바이트만 보므로 로그인에는 두지 않는다. 영문 72자, 한글 24자
     * (2026-11-25).
     */
    public static final int PASSWORD_MAX_BYTES = 72;

    private final LoginAccounts accounts;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    LoginService(LoginAccounts accounts, PasswordEncoder passwordEncoder) {
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode("not-a-password");
    }

    public static boolean fitsPasswordHash(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= PASSWORD_MAX_BYTES;
    }

    /**
     * 아이디·비밀번호가 맞고 사용 중인 계정이면 마지막 로그인 시각을 남긴다. 실패 잠금은 없다 (#100).
     *
     * <ul>
     *   <li>없는 아이디·틀린 비밀번호: 같은 401 {@code LOGIN_FAILED}. 구분해 알려 주면 있는 아이디를 알아낼 수 있다.
     *   <li>비밀번호는 맞는데 사용 중지된 계정: 403 {@code ACCOUNT_INACTIVE}. 비밀번호를 아는 사람에게만 보이므로 아이디가 드러나지 않고, 다시
     *       입력해도 소용없으니 관리자에게 문의하라고 알려 준다 (2026-11-25).
     * </ul>
     */
    @Transactional
    public LoginResult login(String loginId, String password) {
        Optional<LoginAccount> found = accounts.findByLoginId(loginId);
        // 없는 아이디도 비밀번호 비교 시간을 똑같이 써서 응답 시간으로 있는 아이디를 알아내지 못하게 한다
        boolean matches = passwordEncoder.matches(
                password, found.map(LoginAccount::passwordHash).orElse(dummyHash));
        if (found.isEmpty() || !matches) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
        if (!found.get().active()) {
            throw new BusinessException(ErrorCode.ACCOUNT_INACTIVE);
        }
        LoginAccount account = found.get();
        Instant loginAt = accounts.recordLogin(account.id());
        return new LoginResult(loginUser(account, loginAt), profile(account));
    }

    /**
     * 로그인한 요청마다 세션의 계정을 다시 읽는다 (API 명세서 1.3, INV-80, ADR-17). 계정이 삭제·사용 중지됐거나, 로그인한 뒤 역할·권한·비밀번호 등이
     * 바뀌어 {@code tokens_valid_after}가 로그인 시각보다 늦으면 빈 값이다.
     *
     * @param loginAt 세션에 저장한 로그인 시각
     */
    @Transactional(readOnly = true)
    public Optional<SessionAccount> sessionAccount(UUID id, Instant loginAt) {
        return accounts.findById(id)
                .filter(account -> account.allowsSessionFrom(loginAt))
                .map(account -> new SessionAccount(loginUser(account, loginAt), account.mustChangePassword()));
    }

    /** 세션 확인을 통과한 사용자만 부르므로 없으면(그사이 삭제) 401이다. */
    @Transactional(readOnly = true)
    public UserProfile me(UUID id) {
        return accounts.findById(id)
                .map(LoginService::profile)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED));
    }

    /**
     * 지금 비밀번호가 맞으면 새 비밀번호로 바꾸고, 비밀번호 변경 필요 상태를 풀고, {@code tokens_valid_after}를 지금으로 기록해 이 사용자의 모든
     * 세션(이 요청의 세션 포함)을 끊는다 (API 목록 "본인 비밀번호 변경", #100, INV-80). 비밀번호 규칙은 없다. 비밀번호를 바꿔야 하는 상태(처음 로그인·초기화
     * 뒤)에서는 받은 비밀번호를 그대로 쓸 수 없어 {@code PASSWORD_UNCHANGED}다(MS11). 그 밖에는 지금 비밀번호와 같아도 바꾼다.
     *
     * <p>그사이 다른 요청이 비밀번호를 먼저 바꿨으면 지금 비밀번호가 맞지 않는 것과 같으므로 {@code PASSWORD_MISMATCH}다.
     */
    @Transactional
    public void changePassword(UUID id, String currentPassword, String newPassword) {
        LoginAccount account =
                accounts.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHENTICATED));
        if (!passwordEncoder.matches(currentPassword, account.passwordHash())) {
            throw new BusinessException(ErrorCode.PASSWORD_MISMATCH);
        }
        if (account.mustChangePassword() && passwordEncoder.matches(newPassword, account.passwordHash())) {
            throw new BusinessException(ErrorCode.PASSWORD_UNCHANGED);
        }
        if (!accounts.changePassword(id, account.passwordHash(), passwordEncoder.encode(newPassword))) {
            throw new BusinessException(ErrorCode.PASSWORD_MISMATCH);
        }
    }

    private static LoginUser loginUser(LoginAccount account, Instant loginAt) {
        return new LoginUser(account.id(), account.loginId(), account.name(), account.permissions(), loginAt);
    }

    private static UserProfile profile(LoginAccount account) {
        return new UserProfile(
                account.id(),
                account.loginId(),
                account.name(),
                account.role(),
                account.permissions(),
                account.mustChangePassword());
    }

    public record LoginResult(LoginUser user, UserProfile profile) {}

    /** @param mustChangePassword true면 내 정보·본인 비밀번호 변경만 쓸 수 있다 (API 명세서 1.14) */
    public record SessionAccount(LoginUser user, boolean mustChangePassword) {}

    public record UserProfile(
            UUID id, String loginId, String name, RoleRef role, List<String> permissions, boolean mustChangePassword) {}
}
