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
}
