package kr.co.unipoint.asset.user.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 계정 쓰기용 ({@code auth.users}, 테이블 정의서 3절). 계정 관리 화면의 만들기·수정에서 쓴다. 읽기는 {@link UserStore}, 로그인은 {@link
 * UserAccountStore}.
 */
@Entity
@Table(schema = "auth", name = "users")
@SQLRestriction("deleted_at IS NULL")
class UserAccount {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String loginId;

    private String name;

    private String email;

    private String passwordHash;

    @Column(name = "is_active")
    private boolean active;

    private Instant lastLoginAt;

    private Instant tokensValidAfter;

    private boolean mustChangePassword;

    private UUID roleId;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected UserAccount() {}

    private UserAccount(String loginId, String name, String email, String passwordHash, UUID roleId, UUID actorId) {
        this.loginId = loginId;
        this.name = name;
        this.email = blankToNull(email);
        this.passwordHash = passwordHash;
        this.active = true;
        this.mustChangePassword = true;
        this.roleId = roleId;
        this.createdAt = Instant.now();
        this.createdBy = actorId;
    }

    /**
     * 관리자가 만든 계정은 처음 로그인한 뒤 본인 비밀번호를 바꿀 때까지 내 정보·비밀번호 변경·로그아웃만 쓸 수 있다 (API 명세서 1.14, #100).
     *
     * @param email 빈 문자열이면 값 없음 (API 명세서 1.9)
     * @param passwordHash 해시한 처음 비밀번호
     */
    static UserAccount create(
            String loginId, String name, String email, String passwordHash, UUID roleId, UUID actorId) {
        return new UserAccount(loginId, name, email, passwordHash, roleId, actorId);
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /**
     * 보낸 항목만 바꾼다(API 명세서 1.9 수정에서 값 비우기). {@code email}은 빈 문자열이면 비운다. 로그인 ID·역할·사용 여부가 지금과 달라지면 {@code
     * tokens_valid_after}를 지금으로 기록해 그 사람의 세션을 끊는다(INV-80). 이름·이메일만 바꾸면 로그인은 유지된다.
     */
    void change(
            int expectedVersion, String loginId, String name, String email, UUID roleId, Boolean active, UUID actorId) {
        checkVersion(expectedVersion);
        boolean signOut = false;
        if (loginId != null && !loginId.equals(this.loginId)) {
            this.loginId = loginId;
            signOut = true;
        }
        if (name != null) {
            this.name = name;
        }
        if (email != null) {
            this.email = blankToNull(email);
        }
        if (roleId != null && !roleId.equals(this.roleId)) {
            this.roleId = roleId;
            signOut = true;
        }
        if (active != null && active != this.active) {
            this.active = active;
            signOut = true;
        }
        Instant now = Instant.now();
        if (signOut) {
            this.tokensValidAfter = now;
        }
        this.updatedAt = now;
        this.updatedBy = actorId;
    }

    UUID id() {
        return id;
    }

    String loginId() {
        return loginId;
    }

    UUID roleId() {
        return roleId;
    }

    boolean active() {
        return active;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
