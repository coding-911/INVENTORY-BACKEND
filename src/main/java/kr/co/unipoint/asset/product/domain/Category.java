package kr.co.unipoint.asset.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 품목군 ({@code product.product_categories}, 테이블 정의서 3.3). 감사 컬럼·{@code version}이 없는 기준 정보다. 코드는 삭제된 것과도 겹치지
 * 않는다(ADR-13).
 */
@Entity
@Table(schema = "product", name = "product_categories")
@SQLRestriction("deleted_at IS NULL")
public class Category {

    /** 표시 순서의 상한. 하한은 0. */
    public static final int MAX_SORT_ORDER = 9999;

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String code;

    private String name;

    private int sortOrder;

    @Column(name = "is_active")
    private boolean active;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Category() {}

    private Category(String code, String name, int sortOrder) {
        this.code = code;
        this.name = name;
        this.sortOrder = sortOrder;
        this.active = true;
    }

    /** 사용 중으로 만든다. */
    public static Category create(String code, String name, int sortOrder) {
        return new Category(code, name, sortOrder);
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    /** 보낸 항목만 바꾼다. 코드 겹침은 서비스가 먼저 본다. */
    public void change(String code, String name, Integer sortOrder, Boolean active) {
        if (code != null) {
            this.code = code;
        }
        if (name != null) {
            this.name = name;
        }
        if (sortOrder != null) {
            this.sortOrder = sortOrder;
        }
        if (active != null) {
            this.active = active;
        }
    }

    /** 소프트 삭제. 이 품목군을 가리키는 제품이 없는지는 서비스가 행을 잠근 뒤 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }
}
