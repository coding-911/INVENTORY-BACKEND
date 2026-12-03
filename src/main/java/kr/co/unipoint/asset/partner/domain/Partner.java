package kr.co.unipoint.asset.partner.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 거래처 쓰기용 ({@code partner.partners}·{@code partner.partner_roles}, 테이블 정의서 3.8). 화면 조회는 application의 {@code
 * PartnerQueries}. 사업자등록번호는 삭제된 거래처와도 겹치지 않는다(API 명세서 1.9). 이력이 있는지는 서비스가 본다.
 */
@Entity
@Table(schema = "partner", name = "partners")
@SQLRestriction("deleted_at IS NULL")
public class Partner {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String partnerName;

    private String businessRegNo;

    private String address;

    private String phone;

    @ElementCollection
    @CollectionTable(schema = "partner", name = "partner_roles", joinColumns = @JoinColumn(name = "partner_id"))
    @Column(name = "role")
    @Enumerated(EnumType.STRING)
    private Set<PartnerRole> roles = new HashSet<>();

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

    protected Partner() {}

    /** 사용 중으로 만든다. 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9). */
    public static Partner create(PartnerFields fields, UUID actorId) {
        Partner partner = new Partner();
        partner.partnerName = fields.partnerName();
        partner.businessRegNo = blankToNull(fields.businessRegNo());
        partner.address = blankToNull(fields.address());
        partner.phone = blankToNull(fields.phone());
        partner.note = blankToNull(fields.note());
        if (fields.roles() != null) {
            partner.roles.addAll(fields.roles());
        }
        partner.active = true;
        partner.createdAt = Instant.now();
        partner.createdBy = actorId;
        return partner;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 보낸 항목(null 아님)만 바꾼다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). 구분은 보내면 통째로 바뀐다. */
    public void change(PartnerFields fields, UUID actorId) {
        if (fields.partnerName() != null) {
            this.partnerName = fields.partnerName();
        }
        if (fields.businessRegNo() != null) {
            this.businessRegNo = blankToNull(fields.businessRegNo());
        }
        if (fields.address() != null) {
            this.address = blankToNull(fields.address());
        }
        if (fields.phone() != null) {
            this.phone = blankToNull(fields.phone());
        }
        if (fields.note() != null) {
            this.note = blankToNull(fields.note());
        }
        if (fields.roles() != null) {
            this.roles.retainAll(fields.roles());
            this.roles.addAll(fields.roles());
        }
        if (fields.active() != null) {
            this.active = fields.active();
        }
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 소프트 삭제(API 명세서 1.9). 되돌리지 않는다. 이력이 없는지는 서비스가 보고, 담당자는 서비스가 함께 지운다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public String businessRegNo() {
        return businessRegNo;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
