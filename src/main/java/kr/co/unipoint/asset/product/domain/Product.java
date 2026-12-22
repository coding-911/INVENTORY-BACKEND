package kr.co.unipoint.asset.product.domain;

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
 * 제품 쓰기용 ({@code product.products}, 테이블 정의서 3.3). 화면 조회는 application의 {@code ProductQueries}. Item Code는 글자로 받아 앞자리
 * 0을 지키고, 삭제된 제품과도 겹치지 않는다(INV-79). 이력이 있는지·품목군이 사용 중인지는 서비스가 본다.
 */
@Entity
@Table(schema = "product", name = "products")
@SQLRestriction("deleted_at IS NULL")
public class Product {

    private static final String DEFAULT_UNIT = "EA";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String itemCode;

    private String productName;

    private String modelName;

    private UUID categoryId;

    private String manufacturer;

    private String componentRole;

    private String specification;

    private String unit;

    private boolean serialManaged;

    @Column(name = "is_active")
    private boolean active;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Product() {}

    /**
     * 사용 중으로 만든다. 선택 항목의 빈 문자열은 값 없음, 단위가 없으면 EA, 시리얼 관리 여부가 없으면 false(API 명세서 1.9, API 목록 "제품 등록").
     */
    public static Product create(ProductFields fields, UUID actorId) {
        Product product = new Product();
        product.itemCode = fields.itemCode();
        product.productName = fields.productName();
        product.categoryId = fields.categoryId();
        product.modelName = blankToNull(fields.modelName());
        product.manufacturer = blankToNull(fields.manufacturer());
        product.componentRole = blankToNull(fields.componentRole());
        product.specification = blankToNull(fields.specification());
        product.note = blankToNull(fields.note());
        product.unit = fields.unit() == null || fields.unit().isBlank() ? DEFAULT_UNIT : fields.unit();
        product.serialManaged = Boolean.TRUE.equals(fields.serialManaged());
        product.active = true;
        product.createdAt = Instant.now();
        product.createdBy = actorId;
        return product;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /**
     * 보낸 항목(null 아님)만 바꾼다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). 사용 여부는 {@link #deactivate}·{@link #activate}로만
     * 바꾼다.
     */
    public void change(ProductFields fields, UUID actorId) {
        if (fields.itemCode() != null) {
            this.itemCode = fields.itemCode();
        }
        if (fields.productName() != null) {
            this.productName = fields.productName();
        }
        if (fields.categoryId() != null) {
            this.categoryId = fields.categoryId();
        }
        if (fields.modelName() != null) {
            this.modelName = blankToNull(fields.modelName());
        }
        if (fields.manufacturer() != null) {
            this.manufacturer = blankToNull(fields.manufacturer());
        }
        if (fields.componentRole() != null) {
            this.componentRole = blankToNull(fields.componentRole());
        }
        if (fields.specification() != null) {
            this.specification = blankToNull(fields.specification());
        }
        if (fields.note() != null) {
            this.note = blankToNull(fields.note());
        }
        if (fields.unit() != null) {
            this.unit = fields.unit();
        }
        if (fields.serialManaged() != null) {
            this.serialManaged = fields.serialManaged();
        }
        touch(actorId);
    }

    /** 사용 중지(INV-70). 남은 재고·문서가 없는지는 서비스가 본다(INV-71). */
    public void deactivate(UUID actorId) {
        this.active = false;
        touch(actorId);
    }

    /** 다시 사용. 품목군이 사용 중인지는 서비스가 본다. */
    public void activate(UUID actorId) {
        this.active = true;
        touch(actorId);
    }

    /** 소프트 삭제(API 명세서 1.9). 되돌리지 않는다. 이력이 없는지는 서비스가 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public String itemCode() {
        return itemCode;
    }

    public String productName() {
        return productName;
    }

    public UUID categoryId() {
        return categoryId;
    }

    public boolean serialManaged() {
        return serialManaged;
    }

    public String unit() {
        return unit;
    }

    public boolean active() {
        return active;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
