package kr.co.unipoint.asset.warehouse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * 위치 쓰기용 ({@code warehouse.locations}, 테이블 정의서 3.7). 자사 창고 안 위치는 창고를, 외부 위치(수리처·대여처·고객사 현장)는 상대 업체를
 * 가리킨다({@code ck_locations_2}와 같은 규칙, 어기면 {@code LOCATION_TYPE_RULE}). 위치 코드는 삭제된 위치와도 겹치지 않는다. 이력·창고·거래처
 * 상태는 서비스가 본다.
 */
@Entity
@Table(schema = "warehouse", name = "locations")
@SQLRestriction("deleted_at IS NULL")
public class Location {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String locationCode;

    private String locationName;

    @Enumerated(EnumType.STRING)
    private LocationType locationType;

    private UUID warehouseId;

    private UUID partnerId;

    private String zone;

    private String rack;

    private String shelf;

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

    protected Location() {}

    /** 사용 중으로 만든다. 유형이 없으면 INTERNAL. 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9). */
    public static Location create(LocationFields fields, UUID actorId) {
        Location location = new Location();
        location.locationCode = fields.locationCode();
        location.locationName = fields.locationName();
        Placement placement = new Placement(
                fields.locationType() == null ? LocationType.INTERNAL : fields.locationType(),
                fields.warehouseId(),
                fields.partnerId());
        placement.checkTypeRule();
        location.locationType = placement.locationType();
        location.warehouseId = placement.warehouseId();
        location.partnerId = placement.partnerId();
        location.zone = blankToNull(fields.zone());
        location.rack = blankToNull(fields.rack());
        location.shelf = blankToNull(fields.shelf());
        location.note = blankToNull(fields.note());
        location.active = true;
        location.createdAt = Instant.now();
        location.createdBy = actorId;
        return location;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /**
     * 이 항목으로 고치면 될 유형·창고·상대 업체. 값은 바꾸지 않는다(서비스가 바꾸기 전에 검사하도록). 유형을 바꾸면 새 유형에 맞지 않는 쪽(자사 창고로 바꾸면
     * 상대 업체, 외부로 바꾸면 창고)을 비운다. 유형 규칙을 어기면 {@code LOCATION_TYPE_RULE}.
     */
    public Placement placementAfter(LocationFields fields) {
        LocationType type = locationType;
        UUID warehouse = warehouseId;
        UUID partner = partnerId;
        if (fields.locationType() != null && fields.locationType() != type) {
            type = fields.locationType();
            if (type == LocationType.INTERNAL) {
                partner = null;
            } else {
                warehouse = null;
            }
        }
        if (fields.warehouseId() != null) {
            warehouse = fields.warehouseId();
        }
        if (fields.partnerId() != null) {
            partner = fields.partnerId();
        }
        Placement placement = new Placement(type, warehouse, partner);
        placement.checkTypeRule();
        return placement;
    }

    /** 보낸 항목(null 아님)만 바꾼다. 유형·창고·상대 업체는 {@link #placementAfter}와 같이 바뀐다. */
    public void change(LocationFields fields, UUID actorId) {
        Placement placement = placementAfter(fields);
        this.locationType = placement.locationType();
        this.warehouseId = placement.warehouseId();
        this.partnerId = placement.partnerId();
        if (fields.locationCode() != null) {
            this.locationCode = fields.locationCode();
        }
        if (fields.locationName() != null) {
            this.locationName = fields.locationName();
        }
        if (fields.zone() != null) {
            this.zone = blankToNull(fields.zone());
        }
        if (fields.rack() != null) {
            this.rack = blankToNull(fields.rack());
        }
        if (fields.shelf() != null) {
            this.shelf = blankToNull(fields.shelf());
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

    /** 소프트 삭제(API 명세서 1.9). 되돌리지 않는다. 이력이 없는지는 서비스가 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /** 지난 재고 기록의 뜻을 정하는 값(유형·창고·상대 업체). 이력이 있으면 바꿀 수 없다. */
    public Placement placement() {
        return new Placement(locationType, warehouseId, partnerId);
    }

    public UUID id() {
        return id;
    }

    public String locationCode() {
        return locationCode;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** 위치 유형과 가리키는 창고·상대 업체. */
    public record Placement(LocationType locationType, UUID warehouseId, UUID partnerId) {

        /** 자사 창고 위치는 창고만, 외부 위치는 상대 업체만 가리킨다. */
        void checkTypeRule() {
            boolean ok = locationType == LocationType.INTERNAL
                    ? warehouseId != null && partnerId == null
                    : partnerId != null && warehouseId == null;
            if (!ok) {
                throw new BusinessException(ErrorCode.LOCATION_TYPE_RULE);
            }
        }
    }
}
