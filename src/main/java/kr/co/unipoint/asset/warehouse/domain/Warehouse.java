package kr.co.unipoint.asset.warehouse.domain;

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
 * 창고 쓰기용 ({@code warehouse.warehouses}, 테이블 정의서 3.6). 화면 조회는 application의 {@code WarehouseQueries}. 창고 코드는 삭제된 창고와도
 * 겹치지 않는다. 위치가 있는지는 서비스가 본다.
 */
@Entity
@Table(schema = "warehouse", name = "warehouses")
@SQLRestriction("deleted_at IS NULL")
public class Warehouse {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String warehouseCode;

    private String warehouseName;

    private String address;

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

    protected Warehouse() {}

    /** 사용 중으로 만든다. 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9). */
    public static Warehouse create(WarehouseFields fields, UUID actorId) {
        Warehouse warehouse = new Warehouse();
        warehouse.warehouseCode = fields.warehouseCode();
        warehouse.warehouseName = fields.warehouseName();
        warehouse.address = blankToNull(fields.address());
        warehouse.note = blankToNull(fields.note());
        warehouse.active = true;
        warehouse.createdAt = Instant.now();
        warehouse.createdBy = actorId;
        return warehouse;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 보낸 항목(null 아님)만 바꾼다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). */
    public void change(WarehouseFields fields, UUID actorId) {
        if (fields.warehouseCode() != null) {
            this.warehouseCode = fields.warehouseCode();
        }
        if (fields.warehouseName() != null) {
            this.warehouseName = fields.warehouseName();
        }
        if (fields.address() != null) {
            this.address = blankToNull(fields.address());
        }
        if (fields.note() != null) {
            this.note = blankToNull(fields.note());
        }
        if (fields.active() != null) {
            this.active = fields.active();
        }
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 소프트 삭제(API 명세서 1.9). 되돌리지 않는다. 위치가 없는지는 서비스가 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public String warehouseCode() {
        return warehouseCode;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
