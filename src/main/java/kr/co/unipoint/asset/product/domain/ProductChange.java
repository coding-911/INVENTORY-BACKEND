package kr.co.unipoint.asset.product.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 제품 변경 이력 한 줄 ({@code product.product_changes}, #78, INV-72). Item Code·제품명·시리얼 관리 변경과 사용 중지·다시 사용을 남긴다. 쌓기만 하고 고치지 않는다.
 * 필드 이름은 응답 필드 이름({@code itemCode}, {@code productName}, {@code serialManaged}, {@code isActive})이다.
 */
@Entity
@Table(schema = "product", name = "product_changes")
public class ProductChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID productId;

    private String fieldName;

    private String oldValue;

    private String newValue;

    private String reason;

    private UUID changedBy;

    private Instant changedAt;

    protected ProductChange() {}

    /** @param reason 비었으면 null로 남긴다 */
    public static ProductChange of(
            UUID productId, String fieldName, String oldValue, String newValue, String reason, UUID actorId) {
        ProductChange change = new ProductChange();
        change.productId = productId;
        change.fieldName = fieldName;
        change.oldValue = oldValue;
        change.newValue = newValue;
        change.reason = reason == null || reason.isBlank() ? null : reason;
        change.changedBy = actorId;
        change.changedAt = Instant.now();
        return change;
    }
}
