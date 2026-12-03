package kr.co.unipoint.asset.project.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
import kr.co.unipoint.asset.project.application.TradeDocumentUpdate.LineUpdate;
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
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래 문서 목록·상세·등록·수정·삭제·확정 (API 목록 "거래 문서 …"). 권한은 컨트롤러가 보고, 기준일 이전 처리 수량을 바꿀 권한({@code STOCK_ADJUST})은
 * 컨트롤러가 넘긴다. 재고는 바뀌지 않는다(PO-04).
 *
 * <p>상태별로 고칠 수 있는 것(재고 원장 처리 규칙 11절): 작성 중은 모두, 확정은 메모와 기준일 이전 처리 수량만(다른 항목은 3단계 B8에서 연다), 완료는 메모만,
 * 취소는 아무것도 못 고친다.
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

    TradeDocumentService(
            TradeDocumentRepository documents,
            TradeDocumentChangeRepository changes,
            ProjectRepository projects,
            TradeDocumentQueries queries,
            PartnerLookup partners,
            ProductLookup products,
            PeriodClosings periodClosings) {
        this.documents = documents;
        this.changes = changes;
        this.projects = projects;
        this.queries = queries;
        this.partners = partners;
        this.products = products;
        this.periodClosings = periodClosings;
    }

    @Transactional(readOnly = true)
    public Page<TradeDocumentView> list(TradeDocumentFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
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
        lines.forEach(line -> document.addLine(line, actorId));
        save(document);
        return read(document.id());
    }

    /**
     * 보낸 것만 바꾼다. 검사 순서: 없음 404 → version → 상태 → 머리 항목(프로젝트·거래처·문서번호) → 품목(줄·제품·뺄 수 있는지) → 기준일 이전 처리 수량(권한
     * 403 → 마감된 달 {@code PERIOD_CLOSED} INV-55 → 수량 한도). 확정 뒤 수정과 기준일 이전 처리 수량 변경은 변경 이력에 남긴다.
     */
    @Transactional
    public TradeDocumentView update(UUID id, TradeDocumentUpdate update, boolean canAdjustStock, UUID actorId) {
        TradeDocument document = find(id);
        document.checkVersion(update.version());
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

        LinePlan plan = planLines(document, update.lines());
        boolean contentChanged =
                projectChanged || partnerChanged || documentNoChanged || dateChanged || plan.contentChanged();
        checkEditable(document.status(), contentChanged, !plan.openings().isEmpty());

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
        if (!plan.openings().isEmpty()) {
            checkOpenings(plan, canAdjustStock);
        }

        String oldNote = document.note();
        if (contentChanged || noteChanged) {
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
                added.put(i, document.addLine(request.fields(), actorId));
            } else {
                TradeLine line = plan.existing().get(request.id());
                if (!line.sameAs(request.fields())) {
                    document.changeLine(line, request.fields(), actorId);
                }
            }
        }
        plan.removed().forEach(line -> document.removeLine(line, actorId));
        List<OpeningChange> openings = plan.openings().stream()
                .map(o -> o.line() != null ? o : o.withLine(added.get(o.index())))
                .toList();
        openings.forEach(o -> document.changeOpeningFulfilled(o.line(), o.newValue(), actorId));
        save(document);

        List<TradeDocumentChange> log = new ArrayList<>();
        openings.forEach(o -> log.add(TradeDocumentChange.of(
                id, o.line().id(), "openingFulfilledQuantity", o.oldValue(), o.newValue(), actorId)));
        if (noteChanged && document.status() != TradeDocumentStatus.DRAFT) {
            log.add(TradeDocumentChange.of(id, null, "note", oldNote, document.note(), actorId));
        }
        changes.saveAll(log);
        return read(id);
    }

    /**
     * 작성 중·확정이고 처리된 수량(기준일 이전 처리 포함)이 없는 문서만 소프트 삭제한다. 검사 순서: 없음 404 → version → 상태·처리({@code
     * TRADE_DOCUMENT_STATE_INVALID}). 문서번호는 다시 쓸 수 없다(INV-31). 삭제는 변경 이력에 남긴다.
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

    /** 확정은 메모·기준일 이전 처리 수량만, 완료는 메모만, 취소는 아무것도 못 고친다. */
    private static void checkEditable(TradeDocumentStatus status, boolean contentChanged, boolean openingChanged) {
        String message = switch (status) {
            case DRAFT -> null;
            case CONFIRMED -> contentChanged ? "확정 문서는 메모와 기준일 이전 처리 수량만 고칠 수 있습니다" : null;
            case COMPLETED -> contentChanged || openingChanged ? "완료된 문서는 메모만 고칠 수 있습니다" : null;
            case CANCELLED -> "취소된 문서는 고칠 수 없습니다";
        };
        if (message != null) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, message, null, null);
        }
    }

    /** 보낸 품목을 지금 품목과 맞춰 본다. 다른 문서의 줄 id면 400. */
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
     * 새로 고른 제품은 있고 사용 중이어야 한다(INV-70). 처리된 수량이 있는 줄은 제품을 바꿀 수 없고 수량을 처리 수량보다 줄일 수 없다. 기준일 이전 처리 수량이나
     * 변경 이력이 있는 줄은 뺄 수 없다.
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
            if (line == null || !line.productId().equals(request.fields().productId())) {
                checkProduct(found, request.fields().productId(), i);
            }
            if (line != null && line.processedQuantity() > 0) {
                if (!line.productId().equals(request.fields().productId())) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].productId", "HAS_PROCESSING", "처리된 수량이 있는 품목은 제품을 바꿀 수 없습니다");
                }
                int opening = request.openingFulfilledQuantity() == null
                        ? line.openingFulfilledQuantity()
                        : request.openingFulfilledQuantity();
                if (request.fields().quantity() < opening + line.fulfilledQuantity() + line.closedQuantity()) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].quantity", "BELOW_PROCESSED", "처리된 수량보다 적게 줄일 수 없습니다");
                }
            }
        }
        if (!plan.removed().isEmpty()) {
            Set<UUID> withHistory = changes.linesWithHistory(
                    plan.removed().stream().map(TradeLine::id).toList());
            boolean blocked = plan.removed().stream()
                    .anyMatch(line -> line.processedQuantity() > 0 || withHistory.contains(line.id()));
            if (blocked) {
                throw BusinessException.invalidField("lines", "LINE_HAS_HISTORY", "처리나 변경 이력이 있는 품목은 뺄 수 없습니다");
            }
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
    private void save(TradeDocument document) {
        try {
            documents.saveAndFlush(document);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(DOCUMENT_NO_UNIQUE)) {
                throw new BusinessException(ErrorCode.DOCUMENT_NO_DUPLICATE, null, "INV-31", null);
            }
            throw e;
        }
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
