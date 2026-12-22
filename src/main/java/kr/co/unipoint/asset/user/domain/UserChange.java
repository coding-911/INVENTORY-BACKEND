package kr.co.unipoint.asset.user.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 계정 변경 이력 한 줄 ({@code auth.user_changes}, MS10). 역할 배정({@code roleId}, 역할 id)과 사용 여부({@code isActive})를 남긴다. 쌓기만 하고 고치지 않는다. */
@Entity
@Table(schema = "auth", name = "user_changes")
public class UserChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID userId;

    private String fieldName;

    private String oldValue;

    private String newValue;

    private UUID changedBy;

    private Instant changedAt;

    protected UserChange() {}

    public static UserChange of(UUID userId, String fieldName, String oldValue, String newValue, UUID actorId) {
        UserChange change = new UserChange();
        change.userId = userId;
        change.fieldName = fieldName;
        change.oldValue = oldValue;
        change.newValue = newValue;
        change.changedBy = actorId;
        change.changedAt = Instant.now();
        return change;
    }
}
