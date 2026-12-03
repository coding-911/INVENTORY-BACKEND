package kr.co.unipoint.asset.partner.domain;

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
 * 거래처 담당자 쓰기용 ({@code partner.contacts}, 테이블 정의서 3.8). 주 담당자는 거래처마다 한 명이다. 다른 담당자의 주 담당자 해제는 서비스가
 * 한다. 담당자를 가리키는 기록이 없어 언제든 지울 수 있다.
 */
@Entity
@Table(schema = "partner", name = "contacts")
@SQLRestriction("deleted_at IS NULL")
public class Contact {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID partnerId;

    private String name;

    private String department;

    private String position;

    private String phone;

    private String email;

    @Column(name = "is_primary")
    private boolean primary;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Contact() {}

    /** 선택 항목의 빈 문자열은 값 없음, 주 담당자 여부가 없으면 false(API 목록 "담당자 추가"). */
    public static Contact create(UUID partnerId, ContactFields fields, UUID actorId) {
        Contact contact = new Contact();
        contact.partnerId = partnerId;
        contact.name = fields.name();
        contact.department = Partner.blankToNull(fields.department());
        contact.position = Partner.blankToNull(fields.position());
        contact.phone = Partner.blankToNull(fields.phone());
        contact.email = Partner.blankToNull(fields.email());
        contact.primary = Boolean.TRUE.equals(fields.primary());
        contact.createdAt = Instant.now();
        contact.createdBy = actorId;
        return contact;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 보낸 항목(null 아님)만 바꾼다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). */
    public void change(ContactFields fields, UUID actorId) {
        if (fields.name() != null) {
            this.name = fields.name();
        }
        if (fields.department() != null) {
            this.department = Partner.blankToNull(fields.department());
        }
        if (fields.position() != null) {
            this.position = Partner.blankToNull(fields.position());
        }
        if (fields.phone() != null) {
            this.phone = Partner.blankToNull(fields.phone());
        }
        if (fields.email() != null) {
            this.email = Partner.blankToNull(fields.email());
        }
        if (fields.primary() != null) {
            this.primary = fields.primary();
        }
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 소프트 삭제(API 명세서 1.9). */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public UUID id() {
        return id;
    }

    public UUID partnerId() {
        return partnerId;
    }

    public boolean primary() {
        return primary;
    }
}
