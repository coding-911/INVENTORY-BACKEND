package kr.co.unipoint.asset.loan.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.loan.domain.LoanApprovalStatus;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChange;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChangeRepository;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanLineFields;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대차 문서 목록·상세·만들기·수정·삭제·복구·기한 바꾸기·대여 승인 요청 (API 목록 "대차 문서 …"). 권한은 컨트롤러가 보고, 기준일 전 대차를 만들 권한({@code
 * STOCK_ADJUST})은 컨트롤러가 넘긴다. 재고는 바뀌지 않는다(받기·출고·정산은 ⑱-2·⑱-3). 문서의 모든 변경은 변경 이력에 남긴다(INV-53).
 */
@Service
public class LoanService {

    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final LoanDocumentRepository documents;
    private final LoanDocumentChangeRepository changes;
    private final LoanQueries queries;
    private final PartnerLookup partners;
    private final ProductLookup products;
    private final ProjectLookup projects;
    private final ReviewRequests reviews;
    private final Clock clock;

    LoanService(
            LoanDocumentRepository documents,
            LoanDocumentChangeRepository changes,
            LoanQueries queries,
            PartnerLookup partners,
            ProductLookup products,
            ProjectLookup projects,
            ReviewRequests reviews,
            Clock clock) {
        this.documents = documents;
        this.changes = changes;
        this.queries = queries;
        this.partners = partners;
        this.products = products;
        this.projects = projects;
        this.reviews = reviews;
        this.clock = clock;
    }

    /** 문서 하나를 돌려주는 동작의 결과. {@code reviewRequestId}는 승인·확인 요청을 만들었거나 이어 둔 경우만. */
    public record LoanResult(LoanDocumentView document, UUID reviewRequestId) {}

    /** 만들기 입력. {@code reviewerId}는 승인이 필요한 대여에만 쓴다. */
    public record LoanCreate(
            LoanDirection direction,
            UUID partnerId,
            UUID projectId,
            SettlementMethod settlementMethod,
            LocalDate dueDate,
            boolean preCutover,
            String note,
            List<LoanLineFields> lines,
            UUID reviewerId) {}

    /** 수정 입력. 폼 전체를 보낸다(projectId·note를 비우면 지운다). {@code reviewerId}는 승인을 다시 받아야 할 때만 쓴다. */
    public record LoanUpdate(
            int version, UUID partnerId, UUID projectId, String note, List<LoanLineInput> lines, UUID reviewerId) {}

    @Transactional(readOnly = true)
    public Page<LoanDocumentView> list(LoanFilter filter, Pageable pageable) {
        Page<LoanDocumentView> page = queries.findPage(filter, today(), pageable);
        Map<UUID, List<LoanLineView>> lines = queries.findLines(
                page.getContent().stream().map(LoanDocumentView::id).toList());
        return page.map(d -> d.with(lines.getOrDefault(d.id(), List.of()), null));
    }

    /** 품목·변경 이력·정산 기록·승인 요청 결과를 넣는다. 삭제된 문서도 준다. 없으면 404. */
    @Transactional(readOnly = true)
    public LoanDocumentView get(UUID id) {
        return read(id);
    }

    /**
     * 진행 중으로 만든다. 검사 순서: 기준일 전 대차 권한(403) → 승인자(대여) → 상대 업체 → 프로젝트 → 제품(없음·사용 중지 INV-70). 대여는 승인 요청({@code
     * LOAN_OUT})을 함께 만들고, 승인되기 전에는 대여 출고를 할 수 없다(INV-41).
     */
    @Transactional
    public LoanResult create(LoanCreate request, boolean canAdjustStock, UUID actorId) {
        if (request.preCutover() && !canAdjustStock) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "기준일 전 대차는 재고 조정 권한이 있어야 만들 수 있습니다", null, null);
        }
        boolean needsApproval = request.direction() == LoanDirection.OUT && !request.preCutover();
        if (needsApproval) {
            reviews.checkReviewer(request.reviewerId());
        }
        checkPartner(request.partnerId());
        checkProject(request.projectId());
        checkNewProducts(request.lines().stream().map(LoanLineFields::productId).toList(), indexes(request.lines()));
        LocalDate today = today();
        String loanNo = "LN-%s-%06d".formatted(today.format(NUMBER_DATE), documents.nextNumber());
        LoanDocument document = LoanDocument.create(
                loanNo,
                request.direction(),
                request.partnerId(),
                request.projectId(),
                request.settlementMethod(),
                request.dueDate(),
                request.preCutover(),
                request.note(),
                actorId);
        for (int i = 0; i < request.lines().size(); i++) {
            document.addLine(i + 1, request.lines().get(i));
        }
        documents.saveAndFlush(document);
        UUID reviewRequestId = needsApproval ? submitApproval(document, request.reviewerId(), actorId) : null;
        return new LoanResult(read(document.id()), reviewRequestId);
    }

    /**
     * 폼 전체로 고친다. 검사 순서: 없음 404 → version → 상태(진행 중이 아니면 {@code LOAN_STATE_INVALID}) → 상대 업체(받거나 내보낸 것이 있으면 바꿀 수
     * 없음 {@code LOAN_STATE_INVALID}) → 프로젝트 → 품목(받거나 내보내거나 정산한 줄은 제품을 바꾸거나 뺄 수 없고, 수량은 그만큼 아래로 줄일 수 없다) → 승인자. 승인이
     * 필요한 대여의 상대 업체·품목이 바뀌면 승인을 다시 받는다(대기 중인 요청은 닫고 새로 만든다).
     */
    @Transactional
    public LoanResult update(UUID id, LoanUpdate update, UUID actorId) {
        LoanDocument document = find(id);
        document.checkVersion(update.version());
        checkOpen(document);
        boolean partnerChanged = !document.partnerId().equals(update.partnerId());
        boolean projectChanged = !Objects.equals(document.projectId(), update.projectId());
        if (partnerChanged) {
            if (document.hasMovement()) {
                throw new BusinessException(
                        ErrorCode.LOAN_STATE_INVALID, "받거나 내보낸 대차 문서는 상대 업체를 바꿀 수 없습니다", null, null);
            }
            checkPartner(update.partnerId());
        }
        if (projectChanged) {
            checkProject(update.projectId());
        }
        LinePlan plan = planLines(document, update.lines());
        boolean reapprove = document.needsApproval() && (partnerChanged || plan.contentChanged());
        if (reapprove) {
            reviews.checkReviewer(update.reviewerId());
        }

        // native 조회는 먼저 flush하므로 바꾸기 전에 읽어야 version이 한 번만 오른다.
        int nextLineNo = update.lines().stream().anyMatch(l -> l.id() == null) ? documents.maxLineNo(id) + 1 : 0;
        ChangeLog log = new ChangeLog(id, actorId);
        log.add(null, "partnerId", document.partnerId(), update.partnerId());
        log.add(null, "projectId", document.projectId(), update.projectId());
        log.add(null, "note", document.note(), blankToNull(update.note()));
        document.changeHeader(update.partnerId(), update.projectId(), update.note(), actorId);
        List<LoanLine> added = new ArrayList<>();
        for (LoanLineInput input : update.lines()) {
            if (input.id() == null) {
                added.add(document.addLine(nextLineNo++, input.fields()));
                continue;
            }
            LoanLine line = plan.existing().get(input.id());
            log.add(line.id(), "productId", line.productId(), input.fields().productId());
            log.add(line.id(), "quantity", line.quantity(), input.fields().quantity());
            log.add(
                    line.id(),
                    "lineNote",
                    line.note(),
                    blankToNull(input.fields().note()));
            document.changeLine(line, input.fields(), actorId);
        }
        for (LoanLine line : plan.removed()) {
            log.always(line.id(), "lineRemoved", line.quantity(), null, null);
            document.removeLine(line, actorId);
        }
        document.refreshStatus(actorId);
        UUID reviewRequestId = null;
        if (reapprove) {
            if (document.approvalStatus() == LoanApprovalStatus.PENDING) {
                reviews.withdraw(
                        ReviewRequests.LOAN_OUT, ReviewRequests.TARGET_LOAN_DOCUMENT, id, "대차 문서를 고쳐 다시 요청", actorId);
            }
            log.always(null, "approvalStatus", document.approvalStatus(), LoanApprovalStatus.PENDING, null);
            document.requestApproval(actorId);
        }
        LoanDocument saved = documents.saveAndFlush(document);
        // 있는 문서의 저장은 merge라 새 줄은 복사본이 저장되고 id도 복사본에 생긴다. 저장된 문서의 줄을 줄 번호로 찾는다.
        Set<Integer> addedNos = added.stream().map(LoanLine::lineNo).collect(Collectors.toSet());
        saved.lines().stream()
                .filter(line -> addedNos.contains(line.lineNo()))
                .forEach(line -> log.always(line.id(), "lineAdded", null, line.quantity(), null));
        if (reapprove) {
            reviewRequestId = submitApproval(document, update.reviewerId(), actorId);
        }
        changes.saveAllAndFlush(log.entries());
        return new LoanResult(read(id), reviewRequestId);
    }

    /**
     * 받거나 내보내거나 정산한 것이 없는 문서만 소프트 삭제한다. 검사 순서: 없음 404 → version → 움직임({@code LOAN_HAS_HISTORY}). 대기 중인 대여 승인 요청은
     * 닫는다(복구해도 다시 열지 않는다). 대차 번호는 다시 쓰지 않는다. 삭제는 변경 이력에 남긴다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        LoanDocument document = find(id);
        document.checkVersion(version);
        if (document.hasMovement()) {
            throw new BusinessException(ErrorCode.LOAN_HAS_HISTORY);
        }
        List<LoanDocumentChange> log = new ArrayList<>();
        if (document.approvalStatus() == LoanApprovalStatus.PENDING) {
            reviews.withdraw(ReviewRequests.LOAN_OUT, ReviewRequests.TARGET_LOAN_DOCUMENT, id, "대차 문서 삭제", actorId);
            log.add(LoanDocumentChange.of(
                    id,
                    null,
                    "approvalStatus",
                    LoanApprovalStatus.PENDING,
                    LoanApprovalStatus.REQUIRED,
                    null,
                    actorId));
            document.withdrawApproval(actorId);
        }
        document.delete(actorId);
        documents.saveAndFlush(document);
        log.add(LoanDocumentChange.of(id, null, "deleted", null, "true", null, actorId));
        changes.saveAllAndFlush(log);
    }

    /**
     * 삭제된 문서를 되살린다(PRJ-05와 같은 원칙). 지운 거래처·제품을 가리켜도 그대로 되살린다. 재고·배정·정산은 생기지 않는다(INV-54). 검사 순서: 없음·삭제되지
     * 않음 404 → version.
     */
    @Transactional
    public LoanDocumentView restore(UUID id, int version, UUID actorId) {
        int current = documents
                .lockDeleted(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))
                .version();
        if (current != version) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        documents.restore(id, actorId);
        changes.saveAllAndFlush(List.of(LoanDocumentChange.of(id, null, "deleted", "true", "false", null, actorId)));
        return read(id);
    }

    /**
     * 기한을 바로 바꾸고 변경 이력(사유)에 남기며 확인 요청({@code LOAN_DUE_CHANGE})을 만든다(#72). 바꿀 때마다 요청을 하나씩 만든다(INV-77).
     * 검사 순서: 없음 404 → version → 상태({@code LOAN_STATE_INVALID}) → 승인자 → 같은 기한(400 {@code dueDate UNCHANGED}).
     */
    @Transactional
    public LoanResult changeDueDate(
            UUID id, int version, LocalDate dueDate, String reason, UUID reviewerId, UUID actorId) {
        LoanDocument document = find(id);
        document.checkVersion(version);
        checkOpen(document);
        reviews.checkReviewer(reviewerId);
        if (dueDate.equals(document.dueDate())) {
            throw BusinessException.invalidField("dueDate", "UNCHANGED", "지금 기한과 같습니다");
        }
        LocalDate old = document.dueDate();
        document.changeDueDate(dueDate, actorId);
        documents.saveAndFlush(document);
        changes.saveAllAndFlush(List.of(LoanDocumentChange.of(id, null, "dueDate", old, dueDate, reason, actorId)));
        UUID requestId = reviews.requestCheck(
                ReviewRequests.LOAN_DUE_CHANGE,
                ReviewRequests.TARGET_LOAN_DOCUMENT,
                id,
                "%s 기한 %s → %s".formatted(document.loanNo(), old == null ? "없음" : old, dueDate),
                reviewerId,
                actorId);
        return new LoanResult(read(id), requestId);
    }

    /**
     * 반려됐거나 거뒀거나 삭제로 닫힌 대여 승인을 다시 요청한다. 검사 순서: 없음 404 → version → 상태(진행 중이고 승인이 필요한 대여이고 요청 전·반려가 아니면 {@code
     * LOAN_STATE_INVALID}) → 승인자.
     */
    @Transactional
    public LoanResult requestApproval(UUID id, int version, UUID reviewerId, UUID actorId) {
        LoanDocument document = find(id);
        document.checkVersion(version);
        checkOpen(document);
        LoanApprovalStatus status = document.approvalStatus();
        if (status != LoanApprovalStatus.REQUIRED && status != LoanApprovalStatus.REJECTED) {
            throw new BusinessException(
                    ErrorCode.LOAN_STATE_INVALID, "승인 요청 전이거나 반려된 대여 문서만 승인을 요청할 수 있습니다", null, null);
        }
        reviews.checkReviewer(reviewerId);
        document.requestApproval(actorId);
        documents.saveAndFlush(document);
        UUID requestId = submitApproval(document, reviewerId, actorId);
        changes.saveAllAndFlush(List.of(
                LoanDocumentChange.of(id, null, "approvalStatus", status, LoanApprovalStatus.PENDING, null, actorId)));
        return new LoanResult(read(id), requestId);
    }

    /** 대여 승인·반려·거둠을 문서에 적는다(INV-41). 승인한 사람·시각이 문서에 남고, 반려·거둔 사유는 변경 이력에 남는다. 거두면 요청 전으로 돌아간다. */
    @EventListener
    public void onReviewDecided(ReviewDecided decided) {
        if (!ReviewRequests.LOAN_OUT.equals(decided.requestType())) {
            return;
        }
        LoanDocument document = find(decided.targetId());
        LoanApprovalStatus old = document.approvalStatus();
        if (decided.approved()) {
            document.approve(decided.actorId());
        } else if (decided.withdrawn()) {
            document.withdrawApproval(decided.actorId());
        } else {
            document.reject(decided.actorId());
        }
        documents.saveAndFlush(document);
        changes.saveAllAndFlush(List.of(LoanDocumentChange.of(
                document.id(),
                null,
                "approvalStatus",
                old,
                document.approvalStatus(),
                decided.reason(),
                decided.actorId())));
    }

    /** 승인 대기로 저장한 문서의 대여 승인 요청을 만든다. */
    private UUID submitApproval(LoanDocument document, UUID reviewerId, UUID actorId) {
        String partnerName = partners.namesOf(List.of(document.partnerId())).get(document.partnerId());
        return reviews.requestApproval(
                ReviewRequests.LOAN_OUT,
                ReviewRequests.TARGET_LOAN_DOCUMENT,
                document.id(),
                "대여 %s · %s · 품목 %d줄"
                        .formatted(
                                document.loanNo(), partnerName, document.lines().size()),
                reviewerId,
                null,
                actorId);
    }

    private static void checkOpen(LoanDocument document) {
        if (document.status() != LoanStatus.OPEN) {
            throw new BusinessException(ErrorCode.LOAN_STATE_INVALID, "정산이 끝났거나 취소된 대차 문서는 바꿀 수 없습니다", null, null);
        }
    }

    /** 보낸 품목을 지금 품목(뺀 줄 제외)과 맞춰 본다. 새로 고른 제품은 있고 사용 중이어야 한다(INV-70). */
    private LinePlan planLines(LoanDocument document, List<LoanLineInput> inputs) {
        Map<UUID, LoanLine> existing =
                document.lines().stream().collect(Collectors.toMap(LoanLine::id, Function.identity()));
        Set<UUID> kept = new HashSet<>();
        List<UUID> newProducts = new ArrayList<>();
        List<Integer> newIndexes = new ArrayList<>();
        boolean contentChanged = false;
        for (int i = 0; i < inputs.size(); i++) {
            LoanLineInput input = inputs.get(i);
            LoanLineFields fields = input.fields();
            if (input.id() == null) {
                contentChanged = true;
                newProducts.add(fields.productId());
                newIndexes.add(i);
                continue;
            }
            LoanLine line = existing.get(input.id());
            if (line == null || !kept.add(input.id())) {
                throw BusinessException.invalidField("lines[" + i + "].id", "NOT_FOUND", "이 문서의 품목이 아닙니다");
            }
            if (!line.productId().equals(fields.productId())) {
                if (line.hasMovement()) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].productId", "HAS_MOVEMENT", "받거나 내보낸 품목은 제품을 바꿀 수 없습니다. 새 품목을 더해 주세요");
                }
                contentChanged = true;
                newProducts.add(fields.productId());
                newIndexes.add(i);
            }
            if (fields.quantity() < line.minimumQuantity()) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].quantity",
                        "BELOW_MOVED",
                        "받거나 내보내거나 정산한 수량(" + line.minimumQuantity() + ")보다 적게 줄일 수 없습니다");
            }
            if (fields.quantity() != line.quantity()) {
                contentChanged = true;
            }
        }
        List<LoanLine> removed = document.lines().stream()
                .filter(line -> !kept.contains(line.id()))
                .toList();
        if (removed.stream().anyMatch(LoanLine::hasMovement)) {
            throw BusinessException.invalidField("lines", "HAS_MOVEMENT", "받거나 내보낸 품목은 뺄 수 없습니다");
        }
        checkNewProducts(newProducts, newIndexes);
        return new LinePlan(existing, removed, contentChanged || !removed.isEmpty());
    }

    /** @param indexes 제품마다 요청의 줄 위치(오류 필드 이름용) */
    private void checkNewProducts(List<UUID> productIds, List<Integer> indexes) {
        if (productIds.isEmpty()) {
            return;
        }
        Map<UUID, ProductSnapshot> found = products.lockForStock(new LinkedHashSet<>(productIds));
        for (int i = 0; i < productIds.size(); i++) {
            ProductSnapshot product = found.get(productIds.get(i));
            if (product == null) {
                throw BusinessException.invalidField(
                        "lines[" + indexes.get(i) + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            if (!product.active()) {
                throw new BusinessException(
                        ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", productIds.get(i)));
            }
        }
    }

    private static List<Integer> indexes(List<?> values) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            result.add(i);
        }
        return result;
    }

    private void checkPartner(UUID partnerId) {
        boolean active = partners.lockActive(partnerId)
                .orElseThrow(() -> BusinessException.invalidField("partnerId", "NOT_FOUND", "없는 거래처입니다"));
        if (!active) {
            throw BusinessException.invalidField("partnerId", "INACTIVE", "사용 중지된 거래처입니다");
        }
    }

    /** 참고용이라 진행 중인 프로젝트만 새로 고를 수 있다. 비우면 검사하지 않는다. */
    private void checkProject(UUID projectId) {
        if (projectId == null) {
            return;
        }
        ProjectLookup.ProjectState state = projects.lockState(projectId)
                .orElseThrow(() -> BusinessException.invalidField("projectId", "NOT_FOUND", "없는 프로젝트입니다"));
        if (!"ACTIVE".equals(state.status())) {
            throw BusinessException.invalidField("projectId", "PROJECT_CLOSED", "완료·취소된 프로젝트입니다");
        }
    }

    private LoanDocument find(UUID id) {
        return documents.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private LoanDocumentView read(UUID id) {
        LoanDocumentView view =
                queries.findById(id, today()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.with(
                queries.findLines(List.of(id)).getOrDefault(id, List.of()),
                queries.findChanges(id),
                queries.findSettlements(id),
                reviews.latestByTarget(ReviewRequests.TARGET_LOAN_DOCUMENT, id));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** 바뀐 항목만 모은다. */
    private static final class ChangeLog {

        private final UUID loanId;
        private final UUID actorId;
        private final List<LoanDocumentChange> entries = new ArrayList<>();

        ChangeLog(UUID loanId, UUID actorId) {
            this.loanId = loanId;
            this.actorId = actorId;
        }

        void add(UUID lineId, String field, Object oldValue, Object newValue) {
            if (!Objects.equals(oldValue, newValue)) {
                always(lineId, field, oldValue, newValue, null);
            }
        }

        void always(UUID lineId, String field, Object oldValue, Object newValue, String reason) {
            entries.add(LoanDocumentChange.of(loanId, lineId, field, oldValue, newValue, reason, actorId));
        }

        List<LoanDocumentChange> entries() {
            return entries;
        }
    }

    private record LinePlan(Map<UUID, LoanLine> existing, List<LoanLine> removed, boolean contentChanged) {}
}
