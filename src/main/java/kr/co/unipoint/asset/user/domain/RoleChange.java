package kr.co.unipoint.asset.user.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 역할 변경 이력 한 줄 ({@code auth.role_changes}, MS10). 권한({@code permissions}, 권한 코드를 쉼표로 이은 목록, 코드 순)을 남긴다. 쌓기만 하고 고치지 않는다. */
@Entity
@Table(schema = "auth", name = "role_changes")
public class RoleChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID roleId;

    private String fieldName;

    private String oldValue;

    private String newValue;

    private UUID changedBy;

    private Instant changedAt;

    protected RoleChange() {}

    public static RoleChange of(UUID roleId, String fieldName, String oldValue, String newValue, UUID actorId) {
        RoleChange change = new RoleChange();
        change.roleId = roleId;
        change.fieldName = fieldName;
        change.oldValue = oldValue;
        change.newValue = newValue;
        change.changedBy = actorId;
        change.changedAt = Instant.now();
        return change;
    }
}
