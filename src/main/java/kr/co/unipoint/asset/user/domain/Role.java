package kr.co.unipoint.asset.user.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 역할 ({@code auth.roles}, 테이블 정의서 3.2). 권한을 고른 묶음이고 계정은 역할 하나를 갖는다(확정 사항 #106).
 *
 * <p>규칙(권한 매트릭스 1.6, INV-88): 관리자 역할({@code ADMIN})은 고치거나 지울 수 없다(R1). {@code COST_EDIT}이 있으면 {@code
 * COST_VIEW}도 있어야 한다(R3). 그 역할인 계정이 있으면 지울 수 없다(R4, 역할 삭제 서비스가 {@link RoleAssignments}로 본다).
 */
@Entity
@Table(schema = "auth", name = "roles")
@SQLRestriction("deleted_at IS NULL")
public class Role {

    public static final String ADMIN = "ADMIN";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String code;

    private String name;

    private String description;

    @ElementCollection
    @CollectionTable(schema = "auth", name = "role_permissions", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_code")
    private Set<String> permissions = new HashSet<>();

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Role() {}

    private Role(String code, String name, String description, Collection<Permission> permissions, UUID actorId) {
        this.code = code;
        this.name = name;
        this.description = blankToNull(description);
        this.permissions = codes(permissions);
        this.createdAt = Instant.now();
        this.createdBy = actorId;
    }

    /** @param permissions 겹쳐도 하나로 넣는다 */
    public static Role create(
            String code, String name, String description, Collection<Permission> permissions, UUID actorId) {
        return new Role(code, name, description, permissions, actorId);
    }

    /**
     * 보낸 항목만 바꾼다(API 명세서 1.9 수정에서 값 비우기). {@code description}은 빈 문자열이면 비운다. {@code permissions}는 주면 통째로
     * 바꾼다.
     */
    public void change(
            int expectedVersion, String name, String description, Collection<Permission> permissions, UUID actorId) {
        checkWritable(expectedVersion);
        if (name != null) {
            this.name = name;
        }
        if (description != null) {
            this.description = blankToNull(description);
        }
        if (permissions != null) {
            Set<String> next = codes(permissions);
            this.permissions.clear();
            this.permissions.addAll(next);
        }
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 소프트 삭제. 그 역할인 계정이 없는지는 서비스가 역할 행을 잠근 뒤 본다(R4). */
    public void delete(int expectedVersion, UUID actorId) {
        checkWritable(expectedVersion);
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /**
     * 고치거나 지울 수 있는지 먼저 본다. 관리자 역할이면 400 {@code ROLE_LOCKED}(R1), 받은 version이 지금과 다르면 409 {@code
     * VERSION_CONFLICT}(API 명세서 1.6). 서비스는 이름 겹침을 보기 전에 이것을 부른다.
     */
    public void checkWritable(int expectedVersion) {
        if (ADMIN.equals(code)) {
            throw new BusinessException(ErrorCode.ROLE_LOCKED, null, "INV-88", null);
        }
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    /** 권한 코드를 코드 순으로 쉼표로 잇는다(변경 이력 값). 권한이 없으면 빈 문자열. */
    public String permissionList() {
        return String.join(",", new java.util.TreeSet<>(permissions));
    }

    /** R3: 금액 수정에는 금액 보기가 함께 있어야 한다. */
    private static Set<String> codes(Collection<Permission> permissions) {
        Set<String> codes = new HashSet<>();
        permissions.forEach(permission -> codes.add(permission.name()));
        if (codes.contains(Permission.COST_EDIT.name()) && !codes.contains(Permission.COST_VIEW.name())) {
            throw new BusinessException(ErrorCode.ROLE_COST_EDIT_WITHOUT_VIEW, null, "INV-88", null);
        }
        return codes;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
