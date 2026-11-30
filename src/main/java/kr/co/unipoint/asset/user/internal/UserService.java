package kr.co.unipoint.asset.user.internal;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.user.internal.LoginService.RoleRef;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사용자 목록·하나, 계정 만들기·수정 (API 목록 "사용자 목록", "사용자 하나", "계정 만들기", "계정 수정"). {@code USER_MANAGE}는 컨트롤러가 본다. */
@Service
public class UserService {

    private static final String LOGIN_ID_UNIQUE = "ux_users_login_id";

    private final UserStore users;
    private final UserAccountRepository accounts;
    private final RoleStore roles;
    private final PasswordEncoder passwordEncoder;

    UserService(UserStore users, UserAccountRepository accounts, RoleStore roles, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.accounts = accounts;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
    }

    /** 삭제된 계정은 빼고 준다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    @Transactional(readOnly = true)
    public Page<UserView> list(UserFilter filter, Pageable pageable) {
        return users.findPage(filter, pageable);
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public UserView get(UUID id) {
        return users.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 검사 순서: 역할(없거나 삭제됐으면 400 {@code VALIDATION_FAILED}) → 로그인 ID 겹침. 역할 행을 잠가 만드는 사이에 역할이 지워지지 않게 한다(R4).
     * 같은 로그인 ID로 동시에 만들면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다.
     */
    @Transactional
    public UserView create(String loginId, String name, String email, String password, UUID roleId, UUID actorId) {
        if (!roles.lockForAccount(roleId)) {
            throw BusinessException.invalidField("roleId", "NOT_FOUND", "없는 역할입니다");
        }
        if (accounts.existsByLoginId(loginId)) {
            throw new BusinessException(ErrorCode.USER_LOGIN_ID_DUPLICATE);
        }
        UserAccount account =
                UserAccount.create(loginId, name, email, passwordEncoder.encode(password), roleId, actorId);
        return saveAndRead(account);
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 자기 역할·사용 여부 변경({@code USER_SELF_CHANGE}) → 마지막 관리자({@code
     * USER_LAST_ADMIN}) → 새 역할(없거나 삭제됐으면 400 {@code VALIDATION_FAILED}) → 로그인 ID 겹침. 지금과 같은 값을 보내면 바꾸지 않은 것으로
     * 본다.
     *
     * <p>잠금 순서는 관리자 역할 행({@code FOR UPDATE}) → 새 역할 행({@code FOR KEY SHARE}) → 계정 행(저장할 때)이다. 같은 계정을 동시에 고치면
     * {@code @Version}이 늦은 쪽을 409로 막는다.
     */
    @Transactional
    public UserView update(
            UUID id,
            int version,
            String loginId,
            String name,
            String email,
            UUID roleId,
            Boolean active,
            UUID actorId) {
        UserAccount account = accounts.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        account.checkVersion(version);
        boolean roleChanges = roleId != null && !roleId.equals(account.roleId());
        boolean deactivates = Boolean.FALSE.equals(active) && account.active();
        boolean activeChanges = active != null && active != account.active();
        if (id.equals(actorId) && (roleChanges || activeChanges)) {
            throw new BusinessException(ErrorCode.USER_SELF_CHANGE, null, "INV-80", null);
        }
        if ((roleChanges || deactivates) && account.active()) {
            checkNotLastAdmin(account);
        }
        if (roleChanges && !roles.lockForAccount(roleId)) {
            throw BusinessException.invalidField("roleId", "NOT_FOUND", "없는 역할입니다");
        }
        if (loginId != null && !loginId.equals(account.loginId()) && accounts.existsByLoginIdAndIdNot(loginId, id)) {
            throw new BusinessException(ErrorCode.USER_LOGIN_ID_DUPLICATE);
        }
        account.change(version, loginId, name, email, roleId, active, actorId);
        return saveAndRead(account);
    }

    /**
     * 사용 중인 관리자 역할 계정을 줄이려 하면, 관리자 역할 행을 잠근 뒤 다른 사용 중인 관리자가 있는지 본다(INV-80). 잠금 때문에 동시에 줄이는 요청은 앞의 것이
     * 끝난 뒤 그 결과를 보고 판단한다.
     */
    private void checkNotLastAdmin(UserAccount account) {
        UUID adminRoleId = roles.adminRoleId();
        if (!adminRoleId.equals(account.roleId())) {
            return;
        }
        roles.lockAdminRole(adminRoleId);
        if (!users.hasOtherActiveUserWithRole(adminRoleId, account.id())) {
            throw new BusinessException(ErrorCode.USER_LAST_ADMIN, null, "INV-80", null);
        }
    }

    /** 같은 로그인 ID로 동시에 저장하면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. 저장한 내용은 조회와 같은 쿼리로 다시 읽는다. */
    private UserView saveAndRead(UserAccount account) {
        try {
            accounts.saveAndFlush(account);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(LOGIN_ID_UNIQUE)) {
                throw new BusinessException(ErrorCode.USER_LOGIN_ID_DUPLICATE);
            }
            throw e;
        }
        return users.findById(account.id()).orElseThrow();
    }

    /**
     * 사용자 목록 검색 조건. 모두 주지 않으면 조건 없음.
     *
     * @param keyword 로그인 ID·이름에 들어 있는 글자(대소문자 무시). 비었으면 null
     * @param roleCodes 역할 코드 중 하나. 비었으면 모든 역할
     * @param active 사용 여부. null이면 둘 다
     */
    public record UserFilter(String keyword, List<String> roleCodes, Boolean active) {

        public UserFilter {
            keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
            roleCodes = roleCodes == null ? List.of() : List.copyOf(roleCodes);
        }
    }

    /**
     * 응답 객체 {@code User} 한 건 (API 명세서 3절).
     *
     * @param mustChangePassword 만들었거나 비밀번호를 초기화한 뒤 본인이 아직 바꾸지 않았으면 true (API 명세서 1.14)
     * @param lastLoginAt 로그인한 적이 없으면 null
     * @param updatedAt 고친 적이 없으면 null
     */
    public record UserView(
            UUID id,
            String loginId,
            String name,
            String email,
            boolean active,
            boolean mustChangePassword,
            RoleRef role,
            OffsetDateTime lastLoginAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            int version) {}
}
