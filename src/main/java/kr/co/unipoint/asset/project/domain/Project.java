package kr.co.unipoint.asset.project.domain;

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
 * 프로젝트 쓰기용 ({@code project.projects}, 테이블 정의서 5.3). 화면 조회는 application의 {@code ProjectQueries}. 코드는 서버가 붙이고 고칠 수
 * 없다(#97). 스탁 상시 프로젝트(코드 {@value #STOCK_CODE})는 마이그레이션이 넣고 상태를 바꾸거나 지울 수 없다(INV-65).
 */
@Entity
@Table(schema = "project", name = "projects")
@SQLRestriction("deleted_at IS NULL")
public class Project {

    public static final String STOCK_CODE = "STOCK";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String projectCode;

    private String projectName;

    private UUID customerPartnerId;

    @Enumerated(EnumType.STRING)
    private ProjectStatus status;

    private String note;

    private Instant createdAt;

    private UUID createdBy;

    private Instant updatedAt;

    private UUID updatedBy;

    @Version
    private int version;

    private Instant deletedAt;

    private UUID deletedBy;

    protected Project() {}

    /** 진행 중으로 만든다. 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9). */
    public static Project create(String projectCode, ProjectFields fields, UUID actorId) {
        Project project = new Project();
        project.projectCode = projectCode;
        project.projectName = fields.projectName();
        project.customerPartnerId = fields.customerId();
        project.note = blankToNull(fields.note());
        project.status = ProjectStatus.ACTIVE;
        project.createdAt = Instant.now();
        project.createdBy = actorId;
        return project;
    }

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). 서비스는 다른 검사보다 먼저 부른다. */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    /** 보낸 항목(null 아님)만 바꾼다. 메모는 빈 문자열이면 비운다. 상태는 {@link #changeStatus}로. */
    public void change(ProjectFields fields, UUID actorId) {
        if (fields.projectName() != null) {
            this.projectName = fields.projectName();
        }
        if (fields.customerId() != null) {
            this.customerPartnerId = fields.customerId();
        }
        if (fields.note() != null) {
            this.note = blankToNull(fields.note());
        }
        touch(actorId);
    }

    /** 바꿀 수 있는지(문서 상태, INV-66)는 서비스가 본다. 스탁 프로젝트는 400 {@code PROJECT_STOCK_PROTECTED}(INV-65). */
    public void changeStatus(ProjectStatus newStatus, UUID actorId) {
        checkNotStock();
        this.status = newStatus;
        touch(actorId);
    }

    /** 소프트 삭제(API 명세서 1.9). 문서가 없는지는 서비스가 본다. 스탁 프로젝트는 400 {@code PROJECT_STOCK_PROTECTED}(INV-65). */
    public void delete(UUID actorId) {
        checkNotStock();
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    public void checkNotStock() {
        if (stock()) {
            throw new BusinessException(ErrorCode.PROJECT_STOCK_PROTECTED, null, "INV-65", null);
        }
    }

    public boolean stock() {
        return STOCK_CODE.equals(projectCode);
    }

    public UUID id() {
        return id;
    }

    public UUID customerId() {
        return customerPartnerId;
    }

    public ProjectStatus status() {
        return status;
    }

    private void touch(UUID actorId) {
        this.updatedAt = Instant.now();
        this.updatedBy = actorId;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
