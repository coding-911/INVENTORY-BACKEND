package kr.co.unipoint.asset.project.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.project.api.TradeLineAllocations;
import kr.co.unipoint.asset.project.domain.Project;
import kr.co.unipoint.asset.project.domain.ProjectCodes;
import kr.co.unipoint.asset.project.domain.ProjectFields;
import kr.co.unipoint.asset.project.domain.ProjectRepository;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 프로젝트 목록·상세·만들기·수정·삭제 (API 목록 "프로젝트 …"). 권한은 컨트롤러가 본다. */
@Service
public class ProjectService {

    private final ProjectRepository projects;
    private final ProjectCodes codes;
    private final TradeDocumentRepository documents;
    private final ProjectQueries queries;
    private final PartnerLookup partners;
    private final Clock clock;
    private final ObjectProvider<TradeLineAllocations> allocations;

    ProjectService(
            ProjectRepository projects,
            ProjectCodes codes,
            TradeDocumentRepository documents,
            ProjectQueries queries,
            PartnerLookup partners,
            ObjectProvider<TradeLineAllocations> allocations,
            Clock clock) {
        this.allocations = allocations;
        this.projects = projects;
        this.codes = codes;
        this.documents = documents;
        this.queries = queries;
        this.partners = partners;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<ProjectView> list(ProjectFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 문서 목록을 넣는다. 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public ProjectView get(UUID id) {
        return read(id);
    }

    /** 진행 중으로 만든다. 코드는 {@code P-올해-일련번호}(#97). 검사: 고객사(없음·사용 중지). */
    @Transactional
    public ProjectView create(ProjectFields fields, UUID actorId) {
        checkCustomer(fields.customerId());
        String code = codes.next(LocalDate.now(clock).getYear());
        Project project = projects.saveAndFlush(Project.create(code, fields, actorId));
        return read(project.id());
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 고객사 → 상태(스탁 {@code PROJECT_STOCK_PROTECTED}, 문서 조건 {@code
     * PROJECT_STATUS_BLOCKED}, INV-65·66). 지금과 같은 상태는 바꾸지 않은 것으로 본다.
     */
    @Transactional
    public ProjectView update(UUID id, int version, ProjectFields fields, ProjectStatus status, UUID actorId) {
        Project project = projects.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        project.checkVersion(version);
        if (fields.customerId() != null && !fields.customerId().equals(project.customerId())) {
            checkCustomer(fields.customerId());
        }
        boolean statusChanged = status != null && status != project.status();
        if (statusChanged) {
            project.checkNotStock();
            checkStatusChange(id, status);
        }
        // 검사(native 조회는 먼저 flush한다)를 모두 끝낸 뒤 바꿔야 version이 한 번만 오른다.
        project.change(fields, actorId);
        if (statusChanged) {
            project.changeStatus(status, actorId);
        }
        projects.saveAndFlush(project);
        return read(id);
    }

    /** 문서가 하나도 없는(삭제된 문서 포함) 프로젝트만 소프트 삭제한다. 검사 순서: 없음 404 → version → 스탁 → 문서. */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Project project = projects.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        project.checkVersion(version);
        project.checkNotStock();
        if (documents.existsAnyInProject(id)) {
            throw new BusinessException(ErrorCode.PROJECT_HAS_DOCUMENTS, null, "INV-66", null);
        }
        project.delete(actorId);
        projects.saveAndFlush(project);
    }

    /**
     * 완료는 작성 중·확정 문서가 없어야, 취소는 취소되지 않은 문서가 없어야 한다(INV-66). 둘 다 활성 배정이 없어야 한다({@code PROJECT_STATUS_BLOCKED},
     * {@code details.reason} = {@code ACTIVE_ALLOCATIONS}). 진행 중으로 되돌리기는 막지 않는다.
     */
    private void checkStatusChange(UUID projectId, ProjectStatus status) {
        if (status != ProjectStatus.ACTIVE) {
            TradeLineAllocations found = allocations.getIfAvailable();
            if (found != null && found.anyActiveInProject(projectId)) {
                throw new BusinessException(
                        ErrorCode.PROJECT_STATUS_BLOCKED,
                        "활성 배정이 있어 완료하거나 취소할 수 없습니다. 배정을 먼저 풀거나 옮겨 주세요",
                        "INV-66",
                        Map.of("reason", "ACTIVE_ALLOCATIONS"));
            }
        }
        switch (status) {
            case COMPLETED -> {
                if (documents.existsInProject(
                        projectId, List.of(TradeDocumentStatus.DRAFT.name(), TradeDocumentStatus.CONFIRMED.name()))) {
                    throw new BusinessException(
                            ErrorCode.PROJECT_STATUS_BLOCKED, "작성 중이거나 확정된 문서가 있어 완료할 수 없습니다", "INV-66", null);
                }
            }
            case CANCELLED -> {
                if (documents.existsInProject(
                        projectId,
                        List.of(
                                TradeDocumentStatus.DRAFT.name(),
                                TradeDocumentStatus.CONFIRMED.name(),
                                TradeDocumentStatus.COMPLETED.name()))) {
                    throw new BusinessException(
                            ErrorCode.PROJECT_STATUS_BLOCKED, "취소되지 않은 문서가 있어 취소할 수 없습니다", "INV-66", null);
                }
            }
            case ACTIVE -> {}
        }
    }

    private void checkCustomer(UUID customerId) {
        if (customerId == null) {
            return;
        }
        boolean active = partners.lockActive(customerId)
                .orElseThrow(() -> BusinessException.invalidField("customerId", "NOT_FOUND", "없는 거래처입니다"));
        if (!active) {
            throw BusinessException.invalidField("customerId", "INACTIVE", "사용 중지된 거래처입니다");
        }
    }

    private ProjectView read(UUID id) {
        ProjectView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withDocuments(
                queries.findRecentDocuments(id, ProjectView.RECENT_DOCUMENTS), queries.countDocuments(id));
    }
}
