package kr.co.unipoint.asset.user.application;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.user.domain.LastAdminPolicy;
import kr.co.unipoint.asset.user.domain.RoleAssignments;
import kr.co.unipoint.asset.user.domain.UserAccount;
import kr.co.unipoint.asset.user.domain.UserAccountRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사용자 목록·하나, 계정 만들기·수정·삭제 (API 목록 "사용자 목록", "사용자 하나", "계정 만들기", "계정 수정", "계정 삭제"). {@code USER_MANAGE}는 컨트롤러가 본다. */
@Service
public class UserService {

    private static final String LOGIN_ID_UNIQUE = "ux_users_login_id";

    private final UserQueries queries;
    private final UserAccountRepository accounts;
    private final RoleAssignments roleAssignments;
    private final LastAdminPolicy lastAdminPolicy;
    private final PasswordEncoder passwordEncoder;

    UserService(
            UserQueries queries,
            UserAccountRepository accounts,
            RoleAssignments roleAssignments,
            LastAdminPolicy lastAdminPolicy,
            PasswordEncoder passwordEncoder) {
        this.queries = queries;
        this.accounts = accounts;
        this.roleAssignments = roleAssignments;
        this.lastAdminPolicy = lastAdminPolicy;
        this.passwordEncoder = passwordEncoder;
    }

    /** 삭제된 계정은 빼고 준다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    @Transactional(readOnly = true)
    public Page<UserView> list(UserFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public UserView get(UUID id) {
        return queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 검사 순서: 역할(없거나 삭제됐으면 400 {@code VALIDATION_FAILED}) → 로그인 ID 겹침. 역할 행을 잠가 만드는 사이에 역할이 지워지지 않게 한다(R4).
     * 같은 로그인 ID로 동시에 만들면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다.
     */
    @Transactional
    public UserView create(String loginId, String name, String email, String password, UUID roleId, UUID actorId) {
        if (!roleAssignments.lockForAccount(roleId)) {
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
     * USER_LAST_ADMIN}) → 새 역할(없거나 삭제됐으면 400 {@code VALIDATION_FAILED}). 지금과 같은 값을 보내면 바꾸지 않은 것으로 본다. 로그인 ID는
     * 바꿀 수 없다.
     *
     * <p>잠금 순서는 관리자 역할 행({@code FOR UPDATE}) → 새 역할 행({@code FOR KEY SHARE}) → 계정 행(저장할 때)이다. 같은 계정을 동시에 고치면
     * {@code @Version}이 늦은 쪽을 409로 막는다.
     */
    @Transactional
    public UserView update(UUID id, int version, String name, String email, UUID roleId, Boolean active, UUID actorId) {
        UserAccount account = accounts.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        account.checkVersion(version);
        boolean roleChanges = roleId != null && !roleId.equals(account.roleId());
        boolean deactivates = Boolean.FALSE.equals(active) && account.active();
        boolean activeChanges = active != null && active != account.active();
        if (id.equals(actorId) && (roleChanges || activeChanges)) {
            throw new BusinessException(ErrorCode.USER_SELF_CHANGE, null, "INV-80", null);
        }
        if ((roleChanges || deactivates) && account.active()) {
            lastAdminPolicy.checkNotLastAdmin(account);
        }
        if (roleChanges && !roleAssignments.lockForAccount(roleId)) {
            throw BusinessException.invalidField("roleId", "NOT_FOUND", "없는 역할입니다");
        }
        account.change(version, name, email, roleId, active, actorId);
        return saveAndRead(account);
    }

    /**
     * 한 번도 로그인하지 않은 계정만 지운다. 검사 순서: 없음 404 → version → 자기 계정({@code USER_SELF_CHANGE}) → 로그인 기록({@code
     * USER_HAS_HISTORY}) → 마지막 관리자({@code USER_LAST_ADMIN}).
     *
     * <p>잠금 순서는 수정과 같이 관리자 역할 행 → 계정 행이다. 계정 행을 잠근 뒤 로그인 기록을 다시 봐서, 확인과 삭제 사이에 로그인이 끼지 않게 한다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        UserAccount account = accounts.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        account.checkVersion(version);
        if (id.equals(actorId)) {
            throw new BusinessException(ErrorCode.USER_SELF_CHANGE, null, "INV-80", null);
        }
        if (!account.neverLoggedIn()) {
            throw new BusinessException(ErrorCode.USER_HAS_HISTORY);
        }
        if (account.active()) {
            lastAdminPolicy.checkNotLastAdmin(account);
        }
        if (!accounts.lockNeverLoggedIn(id)) {
            throw new BusinessException(ErrorCode.USER_HAS_HISTORY);
        }
        account.delete(version, actorId);
        accounts.flush();
    }

    /** 같은 로그인 ID로 동시에 만들면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. 저장한 내용은 조회와 같은 쿼리로 다시 읽는다. */
    private UserView saveAndRead(UserAccount account) {
        try {
            accounts.saveAndFlush(account);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(LOGIN_ID_UNIQUE)) {
                throw new BusinessException(ErrorCode.USER_LOGIN_ID_DUPLICATE);
            }
            throw e;
        }
        return queries.findById(account.id()).orElseThrow();
    }
}
