package kr.co.unipoint.asset.project.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.LinePriceLocks;
import kr.co.unipoint.asset.project.api.TradeDocumentPriceGaps;
import kr.co.unipoint.asset.project.api.TradeLineAllocations;
import kr.co.unipoint.asset.project.api.TradeLineAllocations.ReleasedAllocation;
import kr.co.unipoint.asset.project.application.TradeDocumentUpdate.LineUpdate;
import kr.co.unipoint.asset.project.domain.DeletedDocument;
import kr.co.unipoint.asset.project.domain.DuplicateDocument;
import kr.co.unipoint.asset.project.domain.ProjectRepository;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentChange;
import kr.co.unipoint.asset.project.domain.TradeDocumentChangeRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentFields;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeLine;
import kr.co.unipoint.asset.project.domain.TradeLineFields;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래 문서 목록·상세·등록·수정·삭제·확정·취소·잔량 마감·매출로 복사·복구 (API 목록 "거래 문서 …"). 권한은 컨트롤러가 보고, 기준일 이전 처리 수량을 바꿀 권한({@code STOCK_ADJUST})은
 * 컨트롤러가 넘긴다. 확정 문서의 거래처·프로젝트를 바꿀 권한({@code RECORD_CORRECT})도 컨트롤러가 넘긴다. 재고는 바뀌지 않는다(PO-04).
 */
@Service
public class TradeDocumentService {

    private static final String DOCUMENT_NO_UNIQUE = "ux_trade_documents_partner_docno";

    private final TradeDocumentRepository documents;
    private final TradeDocumentChangeRepository changes;
    private final ProjectRepository projects;
    private final TradeDocumentQueries queries;
    private final PartnerLookup partners;
    private final ProductLookup products;
    private final PeriodClosings periodClosings;
    private final ObjectProvider<TradeLineAllocations> allocations;
    private final ObjectProvider<LinePriceLocks> priceLocks;
    private final ObjectProvider<TradeDocumentPriceGaps> priceGaps;
    private final Clock clock;

    TradeDocumentService(
            TradeDocumentRepository documents,
            TradeDocumentChangeRepository changes,
            ProjectRepository projects,
            TradeDocumentQueries queries,
            PartnerLookup partners,
            ProductLookup products,
            PeriodClosings periodClosings,
            ObjectProvider<TradeLineAllocations> allocations,
            ObjectProvider<LinePriceLocks> priceLocks,
            ObjectProvider<TradeDocumentPriceGaps> priceGaps,
            Clock clock) {
        this.documents = documents;
        this.changes = changes;
        this.projects = projects;
        this.queries = queries;
        this.partners = partners;
        this.products = products;
        this.periodClosings = periodClosings;
        this.allocations = allocations;
        this.priceLocks = priceLocks;
        this.priceGaps = priceGaps;
        this.clock = clock;
    }

    /** @param priceMissing true면 단가가 빠진 품목이 있는 문서만(RL9). 권한({@code COST_VIEW})은 컨트롤러가 본다 */
    @Transactional(readOnly = true)
    public Page<TradeDocumentView> list(TradeDocumentFilter filter, boolean priceMissing, Pageable pageable) {
        if (!priceMissing) {
            return queries.findPage(filter, pageable);
        }
        TradeDocumentPriceGaps gaps = priceGaps.getIfAvailable();
        return queries.findPage(
                filter.withPriceMissing(gaps == null ? List.of() : gaps.documentsMissingPrice()), pageable);
    }

    /** 여러 문서의 품목(줄 번호 순)을 한 번에 준다. 문서 id → 품목. 품목이 없는 문서는 빠진다(거래 문서 품목 내보내기). */
    @Transactional(readOnly = true)
    public Map<UUID, List<TradeLineView>> linesOf(Collection<UUID> documentIds) {
        return queries.findLinesByDocument(documentIds);
    }

    /** 품목·잔량을 넣는다. 삭제된 문서도 준다. 없으면 404. */
    @Transactional(readOnly = true)
    public TradeDocumentView get(UUID id) {
        return read(id);
    }

    /**
     * 작성 중으로 등록한다. 검사 순서: 프로젝트(없음·진행 중 아님) → 거래처(없음·사용 중지) → 제품(없음·사용 중지 {@code PRODUCT_INACTIVE}, INV-70) →
     * 문서번호 겹침(삭제된 문서 포함 {@code DOCUMENT_NO_DUPLICATE}, INV-31).
     */
    @Transactional
    public TradeDocumentView create(
            TradeType tradeType, TradeDocumentFields header, List<TradeLineFields> lines, UUID actorId) {
        checkProject(header.projectId());
        checkPartner(header.partnerId());
        Map<UUID, ProductSnapshot> found = products.lockForStock(
                lines.stream().map(TradeLineFields::productId).collect(Collectors.toCollection(LinkedHashSet::new)));
        for (int i = 0; i < lines.size(); i++) {
            checkProduct(found, lines.get(i).productId(), i);
        }
        checkDocumentNo(header.partnerId(), header.documentNo(), null);
        TradeDocument document = TradeDocument.create(tradeType, header, actorId);
        for (int i = 0; i < lines.size(); i++) {
            document.addLine(i + 1, lines.get(i), actorId);
        }
        save(document);
        return read(document.id());
    }

    /**
     * 보낸 것만 바꾼다. 상태별로 고칠 수 있는 것은 재고 원장 처리 규칙 11절이다: 작성 중은 모두, 확정은 11.2 조건 안에서, 완료는 메모만, 취소는 아무것도 못
     * 고친다. 검사 순서: 없음 404 → version → 상태 → 거래처·프로젝트 바꾸기(확정 문서는 {@code RECORD_CORRECT} 403, 처리가 있으면 {@code
     * TRADE_DOCUMENT_HAS_PROCESSING}) → 머리 항목 → 품목 → 기준일 이전 처리 수량(권한 403 → 마감된 달 {@code PERIOD_CLOSED} INV-55 → 수량 한도)
     * → 마감된 달에 귀속된 단가({@code PERIOD_CLOSED} INV-85). 작성 중이 아닌 문서의 수정과 기준일 이전 처리 수량 변경은 모두 변경 이력에 남긴다.
     */
    @Transactional
    public TradeDocumentView update(
            UUID id, TradeDocumentUpdate update, boolean canAdjustStock, boolean canCorrectRecord, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(update.version());
        TradeDocumentStatus status = document.status();
        TradeDocumentFields header = update.header();

        boolean projectChanged =
                header.projectId() != null && !header.projectId().equals(document.projectId());
        boolean partnerChanged =
                header.partnerId() != null && !header.partnerId().equals(document.partnerId());
        boolean documentNoChanged =
                header.documentNo() != null && !Objects.equals(blankToNull(header.documentNo()), document.documentNo());
        boolean dateChanged =
                header.documentDate() != null && !header.documentDate().equals(document.documentDate());
        boolean noteChanged = header.note() != null && !Objects.equals(blankToNull(header.note()), document.note());
        boolean headerChanged = projectChanged || partnerChanged || documentNoChanged || dateChanged;

        LinePlan plan = planLines(document, update.lines());
        checkEditable(
                status, headerChanged || plan.contentChanged(), !plan.openings().isEmpty());
        if (projectChanged || partnerChanged) {
            if (status == TradeDocumentStatus.CONFIRMED && !canCorrectRecord) {
                throw new BusinessException(
                        ErrorCode.FORBIDDEN, "확정 문서의 거래처·프로젝트는 기록 정정 권한이 있어야 바꿀 수 있습니다", null, null);
            }
            if (document.hasProcessing()) {
                throw new BusinessException(ErrorCode.TRADE_DOCUMENT_HAS_PROCESSING);
            }
        }
        if (projectChanged) {
            checkProject(header.projectId());
        }
        if (partnerChanged) {
            checkPartner(header.partnerId());
        }
        if (partnerChanged || documentNoChanged) {
            UUID partnerId = partnerChanged ? header.partnerId() : document.partnerId();
            String documentNo = documentNoChanged ? header.documentNo() : document.documentNo();
            checkDocumentNo(partnerId, documentNo, id);
        }
        checkLines(plan);
        checkPlanned(plan);
        if (!plan.openings().isEmpty()) {
            checkOpenings(plan, canAdjustStock);
        }
        checkPriceLocks(document, dateChanged ? header.documentDate() : null, plan);

        // native 조회는 먼저 flush하므로 바꾸기 전에 읽어야 version이 한 번만 오른다.
        int nextLineNo = plan.requests().stream().anyMatch(r -> r.id() == null) ? documents.maxLineNo(id) + 1 : 0;
        ChangeLog log = new ChangeLog(id, actorId, status != TradeDocumentStatus.DRAFT);
        if (headerChanged || noteChanged) {
            if (projectChanged) {
                log.add(null, "projectId", document.projectId(), header.projectId());
            }
            if (partnerChanged) {
                log.add(null, "partnerId", document.partnerId(), header.partnerId());
            }
            if (documentNoChanged) {
                log.add(null, "documentNo", document.documentNo(), blankToNull(header.documentNo()));
            }
            if (dateChanged) {
                log.add(null, "documentDate", document.documentDate(), header.documentDate());
            }
            if (noteChanged) {
                log.add(null, "note", document.note(), blankToNull(header.note()));
            }
            document.change(
                    new TradeDocumentFields(
                            projectChanged ? header.projectId() : null,
                            partnerChanged ? header.partnerId() : null,
                            documentNoChanged ? header.documentNo() : null,
                            dateChanged ? header.documentDate() : null,
                            noteChanged ? header.note() : null),
                    actorId);
        }
        Map<Integer, TradeLine> added = new HashMap<>();
        for (int i = 0; i < plan.requests().size(); i++) {
            LineUpdate request = plan.requests().get(i);
            if (request.id() == null) {
                added.put(i, document.addLine(nextLineNo++, request.fields(), actorId));
            } else {
                TradeLine line = plan.existing().get(request.id());
                if (!line.sameAs(request.fields())) {
                    log.lineChanges(line, request.fields());
                    document.changeLine(line, request.fields(), actorId);
                }
            }
        }
        for (TradeLine line : plan.removed()) {
            log.add(line.id(), "lineRemoved", line.quantity(), null);
            document.removeLine(line, actorId);
        }
        List<OpeningChange> openings = plan.openings().stream()
                .map(o -> o.line() != null ? o : o.withLine(added.get(o.index())))
                .toList();
        openings.forEach(o -> document.changeOpeningFulfilled(o.line(), o.newValue(), actorId));
        TradeDocument saved = save(document);

        // 있는 문서의 저장은 merge라 새 줄은 복사본이 저장되고 id도 복사본에 생긴다. 저장된 문서의 줄을 줄 번호로 찾는다.
        Map<Integer, UUID> savedIds =
                saved.lines().stream().collect(Collectors.toMap(TradeLine::lineNo, TradeLine::id));
        added.values().forEach(line -> log.add(savedIds.get(line.lineNo()), "lineAdded", null, line.quantity()));
        openings.forEach(o ->
                log.always(savedIds.get(o.line().lineNo()), "openingFulfilledQuantity", o.oldValue(), o.newValue()));
        changes.saveAll(log.entries());
        return read(id);
    }

    /**
     * 작성 중·확정이고 처리된 수량(기준일 이전 처리 포함)이 없는 문서만 소프트 삭제한다. 검사 순서: 없음 404 → version → 상태·처리({@code
     * TRADE_DOCUMENT_STATE_INVALID}) → 마감된 달에 귀속된 단가({@code PERIOD_CLOSED} INV-85). 문서번호는 다시 쓸 수 없다(INV-31). 삭제는 변경
     * 이력에 남긴다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(version);
        boolean open =
                document.status() == TradeDocumentStatus.DRAFT || document.status() == TradeDocumentStatus.CONFIRMED;
        if (!open || document.hasProcessing()) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "처리가 있거나 완료·취소된 문서는 삭제할 수 없습니다", null, null);
        }
        checkNoLockedPrice(id, "마감된 달에 귀속된 단가가 있어 삭제할 수 없습니다");
        document.delete(actorId);
        documents.saveAndFlush(document);
        changes.saveAll(List.of(TradeDocumentChange.of(id, null, "deleted", null, "true", actorId)));
    }

    /** 작성 중 → 확정. 검사 순서: 없음 404 → version → 상태({@code TRADE_DOCUMENT_STATE_INVALID}) → 품목이 있는지. */
    @Transactional
    public TradeDocumentView confirm(UUID id, int version, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(version);
        if (document.status() != TradeDocumentStatus.DRAFT) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "작성 중인 문서만 확정할 수 있습니다", null, null);
        }
        if (document.lines().isEmpty()) {
            throw BusinessException.invalidField("lines", "EMPTY", "품목이 없습니다");
        }
        document.confirm(actorId);
        documents.saveAndFlush(document);
        return read(id);
    }

    /**
     * 확정 → 취소. 작성 중인 문서는 삭제한다. 검사 순서: 없음 404 → version → 상태({@code TRADE_DOCUMENT_STATE_INVALID}) → 처리(잔량 마감·기준일
     * 이전 처리 포함)나 이 문서 품목을 출처로 한 활성 배정({@code TRADE_DOCUMENT_HAS_PROCESSING}) → 마감된 달에 귀속된 단가({@code PERIOD_CLOSED}
     * INV-85). 사유와 함께 변경 이력에 남긴다.
     */
    @Transactional
    public TradeDocumentView cancel(UUID id, int version, String reason, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(version);
        if (document.status() != TradeDocumentStatus.CONFIRMED) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "확정된 문서만 취소할 수 있습니다. 작성 중인 문서는 삭제해 주세요", null, null);
        }
        List<UUID> lineIds = document.lines().stream().map(TradeLine::id).toList();
        if (document.hasProcessing() || hasActiveAllocation(lineIds)) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_HAS_PROCESSING);
        }
        checkNoLockedPrice(id, "마감된 달에 귀속된 단가가 있어 취소할 수 없습니다");
        document.cancel(actorId);
        documents.saveAndFlush(document);
        changes.saveAll(List.of(TradeDocumentChange.of(
                id, null, "status", TradeDocumentStatus.CONFIRMED, TradeDocumentStatus.CANCELLED, reason, actorId)));
        return read(id);
    }

    /**
     * 품목의 남은 잔량을 마감한다(재고 원장 처리 규칙 8.1, INV-28). 모든 품목 잔량이 0이 되면 문서는 완료다. 이 품목을 출처로 한 발주 예정 배정은 풀린다(#88).
     * 검사 순서: 없음 404 → version(문서) → 상태(확정만 {@code TRADE_DOCUMENT_STATE_INVALID}) → 품목 없음 404 → 남은 잔량 없음(이미 마감 포함,
     * {@code TRADE_LINE_CLOSED}).
     */
    @Transactional
    public ClosedLine closeLine(UUID id, UUID lineId, int version, String reason, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(version);
        if (document.status() != TradeDocumentStatus.CONFIRMED) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "확정된 문서의 품목만 잔량을 마감할 수 있습니다", null, null);
        }
        TradeLine line = document.lines().stream()
                .filter(l -> l.id().equals(lineId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (line.remainingQuantity() == 0) {
            String message = line.closed() ? "이미 잔량을 마감한 품목입니다" : "남은 잔량이 없습니다";
            throw new BusinessException(ErrorCode.TRADE_LINE_CLOSED, message, "INV-28", null);
        }
        int before = line.closedQuantity();
        document.closeLine(line, reason, actorId);
        document.completeIfDone(actorId);
        documents.saveAndFlush(document);
        changes.saveAll(List.of(
                TradeDocumentChange.of(id, lineId, "closedQuantity", before, line.closedQuantity(), reason, actorId)));
        TradeLineAllocations found = allocations.getIfAvailable();
        List<ReleasedAllocation> released =
                found == null ? List.of() : found.releaseForClosedLine(lineId, null, actorId);
        return new ClosedLine(read(id), released);
    }

    /**
     * 잔량 마감 결과.
     *
     * @param released 풀린 예정 배정
     */
    public record ClosedLine(TradeDocumentView document, List<ReleasedAllocation> released) {}

    /**
     * 매입·선발주 문서를 같은 프로젝트의 작성 중 매출 문서로 복사한다(PRJ-04). 품목의 제품·경로와 잔량 마감한 수량을 뺀 수량을 가져온다. 검사 순서: 없음 404 →
     * 원본 종류·상태({@code TRADE_DOCUMENT_STATE_INVALID}) → 프로젝트 → 거래처 → 제품({@code PRODUCT_INACTIVE}, INV-70) → 문서번호 겹침(INV-31).
     *
     * @param documentDate null이면 오늘
     */
    @Transactional
    public TradeDocumentView copyToSales(
            UUID sourceId, UUID partnerId, String documentNo, LocalDate documentDate, UUID actorId) {
        TradeDocument source =
                documents.findById(sourceId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (source.tradeType() == TradeType.SALES) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "발주서·선발주만 매출서로 복사할 수 있습니다", null, null);
        }
        if (source.status() == TradeDocumentStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "취소된 문서는 복사할 수 없습니다", null, null);
        }
        List<TradeLine> lines = source.lines().stream()
                .filter(line -> line.quantity() - line.closedQuantity() > 0)
                .sorted(Comparator.comparingInt(TradeLine::lineNo))
                .toList();
        if (lines.isEmpty()) {
            throw BusinessException.invalidField("lines", "EMPTY", "복사할 품목이 없습니다");
        }
        checkProject(source.projectId());
        checkPartner(partnerId);
        Map<UUID, ProductSnapshot> found = products.lockForStock(
                lines.stream().map(TradeLine::productId).collect(Collectors.toCollection(LinkedHashSet::new)));
        for (int i = 0; i < lines.size(); i++) {
            checkProduct(found, lines.get(i).productId(), i);
        }
        checkDocumentNo(partnerId, documentNo, null);
        LocalDate date = documentDate == null ? LocalDate.now(clock) : documentDate;
        TradeDocument document = TradeDocument.copyToSales(
                new TradeDocumentFields(source.projectId(), partnerId, documentNo, date, null), sourceId, actorId);
        for (int i = 0; i < lines.size(); i++) {
            TradeLine line = lines.get(i);
            document.addLine(
                    i + 1,
                    new TradeLineFields(line.productId(), line.quantity() - line.closedQuantity(), line.route(), null),
                    actorId);
        }
        save(document);
        return read(document.id());
    }

    /**
     * 삭제된 문서를 되살린다(PRJ-05). 삭제할 때 처리가 없었으므로 다시 생기는 처리는 없다(INV-54). 문서번호는 삭제된 동안에도 다른 문서가 쓸 수 없었다(INV-31).
     * 검사 순서: 없음·삭제되지 않음 404 → version → 프로젝트가 진행 중이 아님({@code TRADE_DOCUMENT_STATE_INVALID}, INV-66).
     */
    @Transactional
    public TradeDocumentView restore(UUID id, int version, UUID actorId) {
        DeletedDocument deleted =
                documents.lockDeleted(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (deleted.version() != version) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
        ProjectStatus projectStatus = projects.lockStatus(deleted.projectId()).orElse(null);
        if (projectStatus != ProjectStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "진행 중인 프로젝트의 문서만 되살릴 수 있습니다", "INV-66", null);
        }
        documents.restore(id, actorId);
        changes.saveAll(List.of(TradeDocumentChange.of(id, null, "deleted", "true", "false", actorId)));
        return read(id);
    }

    /** 완료는 메모만, 취소는 아무것도 못 고친다. 작성 중·확정에서 무엇을 고칠 수 있는지는 각 검사가 본다(11.2). */
    private static void checkEditable(TradeDocumentStatus status, boolean contentChanged, boolean openingChanged) {
        String message = switch (status) {
            case DRAFT, CONFIRMED -> null;
            case COMPLETED -> contentChanged || openingChanged ? "완료된 문서는 메모만 고칠 수 있습니다" : null;
            case CANCELLED -> "취소된 문서는 고칠 수 없습니다";
        };
        if (message != null) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, message, null, null);
        }
    }

    /** 보낸 품목을 지금 품목(뺀 줄 제외)과 맞춰 본다. 다른 문서의 줄이나 뺀 줄 id면 400. */
    private static LinePlan planLines(TradeDocument document, List<LineUpdate> requests) {
        Map<UUID, TradeLine> existing =
                document.lines().stream().collect(Collectors.toMap(TradeLine::id, Function.identity()));
        if (requests == null) {
            return new LinePlan(List.of(), existing, List.of(), List.of(), false);
        }
        Set<UUID> kept = new HashSet<>();
        List<OpeningChange> openings = new ArrayList<>();
        boolean contentChanged = false;
        for (int i = 0; i < requests.size(); i++) {
            LineUpdate request = requests.get(i);
            Integer opening = request.openingFulfilledQuantity();
            if (request.id() == null) {
                contentChanged = true;
                if (opening != null && opening != 0) {
                    openings.add(new OpeningChange(i, null, request.fields().quantity(), 0, opening));
                }
                continue;
            }
            TradeLine line = existing.get(request.id());
            if (line == null || !kept.add(request.id())) {
                throw BusinessException.invalidField("lines[" + i + "].id", "NOT_FOUND", "이 문서의 품목이 아닙니다");
            }
            if (!line.sameAs(request.fields())) {
                contentChanged = true;
            }
            if (opening != null && opening != line.openingFulfilledQuantity()) {
                openings.add(new OpeningChange(
                        i, line, request.fields().quantity(), line.openingFulfilledQuantity(), opening));
            }
        }
        List<TradeLine> removed = document.lines().stream()
                .filter(line -> !kept.contains(line.id()))
                .toList();
        return new LinePlan(requests, existing, removed, openings, contentChanged || !removed.isEmpty());
    }

    /**
     * 재고 원장 처리 규칙 11.2. 새로 고른 제품은 있고 사용 중이어야 한다(INV-70). 처리된 수량(기준일 이전 처리 포함)이 있는 줄은 제품을 바꾸거나 뺄 수 없고,
     * 수량은 처리된 수량보다 줄일 수 없다({@code TRADE_LINE_REDUCE_BLOCKED}). 예정 배정은 {@link #checkPlanned}가 본다.
     */
    private void checkLines(LinePlan plan) {
        Set<UUID> newProducts = new LinkedHashSet<>();
        for (LineUpdate request : plan.requests()) {
            TradeLine line = request.id() == null ? null : plan.existing().get(request.id());
            if (line == null || !line.productId().equals(request.fields().productId())) {
                newProducts.add(request.fields().productId());
            }
        }
        Map<UUID, ProductSnapshot> found = products.lockForStock(newProducts);
        for (int i = 0; i < plan.requests().size(); i++) {
            LineUpdate request = plan.requests().get(i);
            TradeLine line = request.id() == null ? null : plan.existing().get(request.id());
            if (line == null) {
                checkProduct(found, request.fields().productId(), i);
                continue;
            }
            if (!line.productId().equals(request.fields().productId())) {
                if (line.processedQuantity() > 0) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].productId",
                            "HAS_PROCESSING",
                            "처리된 수량이 있는 품목은 제품을 바꿀 수 없습니다. 새 품목을 더하고 이 품목의 수량을 줄여 주세요");
                }
                checkProduct(found, request.fields().productId(), i);
            }
            // 기준일 이전 처리 수량을 함께 바꾸면 그 한도는 checkOpenings가 본다.
            int processed = line.processedQuantity();
            if (request.fields().quantity() < processed) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_REDUCE_BLOCKED,
                        null,
                        null,
                        Map.of("lineNo", line.lineNo(), "processedQuantity", processed));
            }
        }
        if (plan.removed().stream().anyMatch(line -> line.processedQuantity() > 0)) {
            throw BusinessException.invalidField(
                    "lines", "HAS_PROCESSING", "처리된 수량이 있는 품목은 뺄 수 없습니다. 수량을 줄이거나 잔량을 마감해 주세요");
        }
    }

    /**
     * 예정 배정이 걸린 품목(#88): 수량은 처리된 수량(기준일 이전 처리를 바꾸면 새 값) + 예정 배정보다 줄일 수 없고({@code TRADE_LINE_REDUCE_BLOCKED}), 제품을
     * 바꾸거나 직납으로 바꾸거나 뺄 수 없다(400 {@code HAS_PLANNED}).
     */
    private void checkPlanned(LinePlan plan) {
        TradeLineAllocations found = allocations.getIfAvailable();
        if (found == null || plan.existing().isEmpty()) {
            return;
        }
        Map<UUID, Integer> planned = found.plannedByLine(plan.existing().keySet());
        if (planned.isEmpty()) {
            return;
        }
        Map<UUID, Integer> openings = new HashMap<>();
        plan.openings().stream()
                .filter(o -> o.line() != null)
                .forEach(o -> openings.put(o.line().id(), o.newValue()));
        for (int i = 0; i < plan.requests().size(); i++) {
            LineUpdate request = plan.requests().get(i);
            TradeLine line = request.id() == null ? null : plan.existing().get(request.id());
            Integer plannedQuantity = line == null ? null : planned.get(line.id());
            if (plannedQuantity == null) {
                continue;
            }
            if (!line.productId().equals(request.fields().productId())) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].productId", "HAS_PLANNED", "예정 배정이 걸린 품목은 제품을 바꿀 수 없습니다. 배정을 먼저 풀어 주세요");
            }
            if (request.fields().route() == TradeRoute.DIRECT) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].route", "HAS_PLANNED", "예정 배정이 걸린 품목은 직납으로 바꿀 수 없습니다. 배정을 먼저 풀어 주세요");
            }
            int processed = openings.getOrDefault(line.id(), line.openingFulfilledQuantity())
                    + line.fulfilledQuantity()
                    + line.closedQuantity();
            if (request.fields().quantity() < processed + plannedQuantity) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("lineNo", line.lineNo());
                details.put("processedQuantity", processed);
                details.put("plannedQuantity", plannedQuantity);
                throw new BusinessException(ErrorCode.TRADE_LINE_REDUCE_BLOCKED, null, "#88", details);
            }
        }
        if (plan.removed().stream().anyMatch(line -> planned.containsKey(line.id()))) {
            throw BusinessException.invalidField("lines", "HAS_PLANNED", "예정 배정이 걸린 품목은 뺄 수 없습니다. 배정을 먼저 풀어 주세요");
        }
    }

    /** {@code STOCK_ADJUST}만, 첫 월 마감 전까지(INV-55). 기준일 이전 처리 + 처리 + 마감은 수량을 넘지 못한다. */
    private void checkOpenings(LinePlan plan, boolean canAdjustStock) {
        if (!canAdjustStock) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "기준일 이전 처리 수량은 재고 조정 권한이 있어야 바꿀 수 있습니다", null, null);
        }
        if (periodClosings.anyClosed()) {
            throw new BusinessException(ErrorCode.PERIOD_CLOSED, "마감된 달이 있어 기준일 이전 처리 수량을 바꿀 수 없습니다", "INV-55", null);
        }
        for (OpeningChange o : plan.openings()) {
            int fulfilled = o.line() == null ? 0 : o.line().fulfilledQuantity();
            int closed = o.line() == null ? 0 : o.line().closedQuantity();
            if (o.newValue() < 0 || o.newValue() + fulfilled + closed > o.quantity()) {
                throw BusinessException.invalidField(
                        "lines[" + o.index() + "].openingFulfilledQuantity",
                        "EXCEEDS_QUANTITY",
                        "기준일 이전 처리 수량은 0 이상, 수량 − 처리 − 마감 이하여야 합니다");
            }
        }
    }

    private void checkProject(UUID projectId) {
        ProjectStatus status = projects.lockStatus(projectId)
                .orElseThrow(() -> BusinessException.invalidField("projectId", "NOT_FOUND", "없는 프로젝트입니다"));
        if (status != ProjectStatus.ACTIVE) {
            throw BusinessException.invalidField("projectId", "PROJECT_CLOSED", "완료·취소된 프로젝트에는 문서를 넣을 수 없습니다");
        }
    }

    private void checkPartner(UUID partnerId) {
        boolean active = partners.lockActive(partnerId)
                .orElseThrow(() -> BusinessException.invalidField("partnerId", "NOT_FOUND", "없는 거래처입니다"));
        if (!active) {
            throw BusinessException.invalidField("partnerId", "INACTIVE", "사용 중지된 거래처입니다");
        }
    }

    private static void checkProduct(Map<UUID, ProductSnapshot> found, UUID productId, int index) {
        ProductSnapshot product = found.get(productId);
        if (product == null) {
            throw BusinessException.invalidField("lines[" + index + "].productId", "NOT_FOUND", "없는 제품입니다");
        }
        if (!product.active()) {
            throw new BusinessException(ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", productId));
        }
    }

    /** 같은 거래처에서 삭제된 문서까지 본다(INV-31). 겹치면 {@code details}에 기존 문서. */
    private void checkDocumentNo(UUID partnerId, String documentNo, UUID exceptId) {
        String value = blankToNull(documentNo);
        if (value == null) {
            return;
        }
        documents.findDuplicate(partnerId, value, exceptId).ifPresent((DuplicateDocument existing) -> {
            throw new BusinessException(ErrorCode.DOCUMENT_NO_DUPLICATE, null, "INV-31", existing);
        });
    }

    /** 같은 번호로 동시에 등록·변경하면 늦은 쪽이 유니크 인덱스에 막혀 같은 오류가 된다. 트랜잭션이 깨져 {@code details}는 비운다. */
    private TradeDocument save(TradeDocument document) {
        try {
            return documents.saveAndFlush(document);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(DOCUMENT_NO_UNIQUE)) {
                throw new BusinessException(ErrorCode.DOCUMENT_NO_DUPLICATE, null, "INV-31", null);
            }
            throw e;
        }
    }

    private boolean hasActiveAllocation(List<UUID> lineIds) {
        TradeLineAllocations found = allocations.getIfAvailable();
        return found != null && !lineIds.isEmpty() && found.anyActive(lineIds);
    }

    private TradeDocument find(UUID id) {
        return documents.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private TradeDocumentView read(UUID id) {
        TradeDocumentView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withLines(queries.findLines(id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** 작성 중이 아닌 문서의 변경을 모은다(테이블 정의서 5.6). 기준일 이전 처리 수량은 상태와 관계없이 남긴다. */
    private static final class ChangeLog {

        private final UUID documentId;
        private final UUID actorId;
        private final boolean enabled;
        private final List<TradeDocumentChange> entries = new ArrayList<>();

        ChangeLog(UUID documentId, UUID actorId, boolean enabled) {
            this.documentId = documentId;
            this.actorId = actorId;
            this.enabled = enabled;
        }

        void add(UUID lineId, String field, Object oldValue, Object newValue) {
            if (enabled) {
                always(lineId, field, oldValue, newValue);
            }
        }

        void always(UUID lineId, String field, Object oldValue, Object newValue) {
            entries.add(TradeDocumentChange.of(documentId, lineId, field, oldValue, newValue, actorId));
        }

        /** 바뀌는 항목만. 경로를 보내지 않으면 창고 경유, 메모는 빈 문자열이면 비운다. */
        void lineChanges(TradeLine line, TradeLineFields fields) {
            if (!line.productId().equals(fields.productId())) {
                add(line.id(), "productId", line.productId(), fields.productId());
            }
            if (line.quantity() != fields.quantity()) {
                add(line.id(), "quantity", line.quantity(), fields.quantity());
            }
            TradeRoute route = fields.route() == null ? TradeRoute.WAREHOUSE : fields.route();
            if (line.route() != route) {
                add(line.id(), "route", line.route(), route);
            }
            if (!Objects.equals(line.note(), blankToNull(fields.note()))) {
                add(line.id(), "note", line.note(), blankToNull(fields.note()));
            }
        }

        List<TradeDocumentChange> entries() {
            return entries;
        }
    }

    /**
     * 귀속월이 마감된 단가가 있는 품목의 수량을 바꾸거나 빼거나, 그런 단가가 귀속일로 쓰는 문서 일자를 바꾸면 400 {@code PERIOD_CLOSED} (#103, INV-85).
     * 단가로 계산한 금액이 마감된 달에서 바뀌기 때문이다.
     *
     * @param newDate 문서 일자를 바꾸지 않으면 null
     */
    private void checkPriceLocks(TradeDocument document, LocalDate newDate, LinePlan plan) {
        LinePriceLocks locks = priceLocks.getIfAvailable();
        if (locks == null) {
            return;
        }
        if (newDate != null && locks.documentDateLocked(document.id(), newDate)) {
            throw new BusinessException(ErrorCode.PERIOD_CLOSED, "마감된 달에 귀속된 단가가 있어 문서 일자를 바꿀 수 없습니다", "INV-85", null);
        }
        Set<UUID> touched = new HashSet<>();
        plan.removed().forEach(line -> touched.add(line.id()));
        plan.requests().stream()
                .filter(request -> request.id() != null)
                .filter(request -> plan.existing().get(request.id()).quantity()
                        != request.fields().quantity())
                .forEach(request -> touched.add(request.id()));
        if (touched.isEmpty()) {
            return;
        }
        Set<UUID> locked = locks.lockedLines(document.id());
        if (touched.stream().anyMatch(locked::contains)) {
            throw new BusinessException(
                    ErrorCode.PERIOD_CLOSED, "마감된 달에 귀속된 단가가 있는 품목은 수량을 바꾸거나 뺄 수 없습니다", "INV-85", null);
        }
    }

    /** 귀속월이 마감된 단가가 있으면 400 {@code PERIOD_CLOSED} (#103, INV-85). 문서를 취소·삭제하면 그 금액이 빠지기 때문이다. */
    private void checkNoLockedPrice(UUID documentId, String message) {
        LinePriceLocks locks = priceLocks.getIfAvailable();
        if (locks != null && !locks.lockedLines(documentId).isEmpty()) {
            throw new BusinessException(ErrorCode.PERIOD_CLOSED, message, "INV-85", null);
        }
    }

    private record LinePlan(
            List<LineUpdate> requests,
            Map<UUID, TradeLine> existing,
            List<TradeLine> removed,
            List<OpeningChange> openings,
            boolean contentChanged) {}

    /** @param line 새 줄이면 저장 전까지 null */
    private record OpeningChange(int index, TradeLine line, int quantity, int oldValue, int newValue) {

        OpeningChange withLine(TradeLine value) {
            return new OpeningChange(index, value, quantity, oldValue, newValue);
        }
    }
}
