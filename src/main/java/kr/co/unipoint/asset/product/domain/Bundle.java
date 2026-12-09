package kr.co.unipoint.asset.product.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 구성 묶음 ({@code product.bundles}·{@code bundle_components}, 테이블 정의서 3.5). 묶음 자체의 재고는 없다(KIT-01). 코드는 삭제된 것과도
 * 겹치지 않는다(ADR-13). 구성을 바꿔도 지난 납품 회차는 그대로다(세트 수·구성품별 수량·구성품 부족이 회차에 남음, #90).
 */
@Entity
@Table(schema = "product", name = "bundles")
@SQLRestriction("deleted_at IS NULL")
public class Bundle {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String bundleCode;

    private String bundleName;

    @Column(name = "is_active")
    private boolean active;

    private String note;

    @ElementCollection
    @CollectionTable(schema = "product", name = "bundle_components", joinColumns = @JoinColumn(name = "bundle_id"))
    private List<BundleComponent> components = new ArrayList<>();

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Bundle() {}

    /** 사용 중으로 만든다. 비고의 빈 문자열은 값 없음. */
    public static Bundle create(
            String bundleCode, String bundleName, String note, List<BundleComponent> components, UUID actorId) {
        Bundle bundle = new Bundle();
        bundle.bundleCode = bundleCode;
        bundle.bundleName = bundleName;
        bundle.note = blankToNull(note);
        bundle.active = true;
        bundle.components.addAll(components);
        bundle.createdAt = Instant.now();
        bundle.createdBy = actorId;
        return bundle;
    }

    /** 보낸 항목만 바꾼다. 구성품은 보내면 통째로 바꾼다. 코드 겹침·구성품 검사는 서비스가 먼저 본다. */
    public void change(
            String bundleCode,
            String bundleName,
            String note,
            Boolean active,
            List<BundleComponent> components,
            UUID actorId) {
        if (bundleCode != null) {
            this.bundleCode = bundleCode;
        }
        if (bundleName != null) {
            this.bundleName = bundleName;
        }
        if (note != null) {
            this.note = blankToNull(note);
        }
        if (active != null) {
            this.active = active;
        }
        if (components != null) {
            this.components.clear();
            this.components.addAll(components);
        }
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    /** 소프트 삭제. 납품에 쓴 적이 없는지는 서비스가 행을 잠근 뒤 본다. */
    public void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, null, null, null);
        }
    }

    public UUID id() {
        return id;
    }

    public String bundleCode() {
        return bundleCode;
    }

    public List<BundleComponent> components() {
        return List.copyOf(components);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
