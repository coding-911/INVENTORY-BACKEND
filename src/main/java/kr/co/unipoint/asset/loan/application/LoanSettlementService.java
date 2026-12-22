package kr.co.unipoint.asset.loan.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.BusinessDates;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanSettlementLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SettlementKind;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanSettlement;
import kr.co.unipoint.asset.loan.domain.LoanSettlementRepository;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.loan.domain.SettlementStatus;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * 대차 정산 (API 목록 "대차 정산", 재고 원장 처리 규칙 13.2·13.3, #83). 문서의 정산 방식과 방향대로 재고를 처리하고({@link InventoryCommands#loanSettle})
 * 정산 기록을 남기고 품목의 정산 수량을 올린다. 모두 정산하면 정산 완료. ① 현물의 동급 모델은 {@code APPROVE} 승인 뒤에 반영한다(#40).
 *
 * <p>잠금 순서: 전환 거래 문서 → 대차 문서 → (재고). 직납(거래 문서 → 대차 문서)과 같다. 재고가 움직인 정산은 S-49 처리 취소로 되돌리고({@link
 * LoanSettlementReversals}), 이미 내보낸 것의 전환(처리 묶음 없음)은 {@link #cancel}로 되돌린다.
 */
@Service
public class LoanSettlementService {

    private final LoanDocumentRepository documents;
    private final LoanSettlementRepository settlements;
    private final LoanMovementQueries movements;
    private final InventoryCommands inventory;
    private final TradeFulfillments trades;
    private final BusinessDates businessDates;
    private final ProductLookup products;
    private final ReviewRequests reviews;
    private final JsonMapper json;
    private final Clock clock;

    LoanSettlementService(
            LoanDocumentRepository documents,
            LoanSettlementRepository settlements,
            LoanMovementQueries movements,
            InventoryCommands inventory,
            TradeFulfillments trades,
            BusinessDates businessDates,
            ProductLookup products,
            ReviewRequests reviews,
            JsonMapper json,
            Clock clock) {
        this.documents = documents;
        this.settlements = settlements;
        this.movements = movements;
        this.inventory = inventory;
        this.trades = trades;
        this.businessDates = businessDates;
        this.products = products;
        this.reviews = reviews;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param tradeDocumentId ② 전환이면 필수: 차입은 그 업체의 매입 문서, 대여는 매출 문서
     * @param reviewerId 동급 모델 줄이 있으면 필수: 승인할 {@code APPROVE} 권한자
     */
    public record Settle(
            LocalDate businessDate, UUID tradeDocumentId, String note, UUID reviewerId, List<SettleLine> lines) {

        Settle on(LocalDate date) {
            return new Settle(date, tradeDocumentId, note, reviewerId, lines);
        }
    }

    /**
     * @param fromLocationId 나가는 자리(상환: 자사 창고, 차입 반환: 자사 창고·수리처·고객사 현장, 대여 쪽: 그 업체의 대여처). 차입 전환은 재고에 있으면 그 자리,
     *     이미 내보냈으면(납품 등) 비운다
     * @param toLocationId 대여 회수·현물 회수에서 받을 자사 창고 위치
     * @param stockCondition 차입 반환·차입 전환에서 나가는 재고 상태. 비우면 정상
     * @param equipmentIds 시리얼 제품이면 나가는 장비(차입 상환은 우리 장비, 그 밖에는 이 대차로 받거나 내보낸 장비)
     * @param serialNos 현물 회수에서 받는 시리얼(시리얼 제품이면 수량만큼, 모르면 빈 값)
     * @param tradeLineId ② 전환이면 거래 문서의 품목
     * @param settledProductId ① 현물에서 실제로 주고받는 제품이 대차 품목과 다르면(동급 모델) 그 제품: 상환은 보내는 우리 제품, 현물 회수는 받는 제품. 비우거나
     *     같으면 같은 모델
     */
    public record SettleLine(
            UUID loanLineId,
            int quantity,
            UUID fromLocationId,
            UUID toLocationId,
            StockCondition stockCondition,
            List<UUID> equipmentIds,
            List<String> serialNos,
            UUID tradeLineId,
            UUID settledProductId) {

        public SettleLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
            serialNos = serialNos == null ? List.of() : serialNos;
        }
    }

    /**
     * @param transactionId 재고가 움직였으면 그 처리 묶음, 아니면 null
     * @param reviewRequestId 동급 모델이라 승인을 요청했으면 그 요청(정산 기록은 승인 대기), 아니면 null
     */
    public record Settled(List<UUID> settlementIds, UUID transactionId, UUID reviewRequestId) {}

    /**
     * 검사 순서: (전환) 거래 문서 잠금 → 대차 문서(없음 404, 진행 중이 아님 {@code LOAN_STATE_INVALID}) → 대차 품목(문서에 없음 400, 정산할 수 있는 수량(받은·내보낸
     * 수량 − 정산 수량 − 승인 대기 수량) 초과 {@code LOAN_EXCEEDS_REMAINING}) → 자리·장비(비움 400, 이 대차로 받거나 내보낸 장비가 아님 {@code
     * LOAN_MISMATCH}) → (전환) 거래 문서(없음·구분·상태·업체·품목·잔량) → (동급 모델) 제품·승인자 → 재고 처리({@link InventoryCommands#loanSettle}). 재고가
     * 움직이지 않는 정산은 업무 날짜만 본다.
     *
     * <p>동급 모델 줄이 하나라도 있으면(① 현물만) 요청 전체를 승인 대기로 둔다: 정산 기록을 승인 대기로 만들고 {@code EQUIVALENT_SETTLEMENT} 승인을 요청한다.
     * 재고는 승인할 때 그날 날짜로 다시 검사해 움직인다({@link #onReviewDecided}, 폐기 승인과 같다).
     */
    @Transactional
    public Settled settle(UUID loanId, Settle request, String requestId, boolean canCorrectRecords, UUID actorId) {
        FulfillmentDocument trade = request.tradeDocumentId() == null
                ? null
                : trades.lock(request.tradeDocumentId())
                        .orElseThrow(
                                () -> BusinessException.invalidField("tradeDocumentId", "NOT_FOUND", "없는 거래 문서입니다"));
        LoanDocument document =
                documents.findForUpdate(loanId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<LoanLine> lines = check(document, trade, request, List.of());
        if (equivalent(lines, request.lines())) {
            return hold(document, lines, request, canCorrectRecords, actorId);
        }
        boolean convert = document.settlementMethod() == SettlementMethod.CONVERT;
        List<SettleLine> requested = request.lines();
        UUID transactionId = move(document, lines, request, requestId, canCorrectRecords, actorId);
        if (transactionId == null) {
            businessDates.checkPosting(request.businessDate(), canCorrectRecords);
        }
        if (convert) {
            Map<UUID, Integer> byTradeLine = new LinkedHashMap<>();
            requested.forEach(line -> byTradeLine.merge(line.tradeLineId(), line.quantity(), Integer::sum));
            trades.record(
                    trade.id(),
                    byTradeLine.entrySet().stream()
                            .map(e -> new LineFulfillment(e.getKey(), e.getValue(), null))
                            .toList(),
                    transactionId,
                    actorId);
            document.linkConversion(trade.id(), actorId);
        }

        List<LoanSettlement> records = new ArrayList<>();
        for (int i = 0; i < requested.size(); i++) {
            SettleLine line = requested.get(i);
            LoanLine loanLine = lines.get(i);
            UUID lineTransaction = line.fromLocationId() == null ? null : transactionId;
            UUID tradeDocumentId = convert ? trade.id() : null;
            if (line.equipmentIds().isEmpty()) {
                records.add(posted(
                        document, loanLine, request, line.quantity(), null, lineTransaction, tradeDocumentId, actorId));
            } else {
                for (UUID equipmentId : line.equipmentIds()) {
                    records.add(posted(
                            document, loanLine, request, 1, equipmentId, lineTransaction, tradeDocumentId, actorId));
                }
            }
            document.settle(loanLine, line.quantity(), actorId);
        }
        documents.saveAndFlush(document);
        List<LoanSettlement> saved = settlements.saveAllAndFlush(records);
        return new Settled(saved.stream().map(LoanSettlement::id).toList(), transactionId, null);
    }

    /**
     * 동급 모델 정산 승인·반려·거둠(대기함에서, 같은 트랜잭션). 승인하면 그날 날짜로 요청을 다시 검사하고(진행 중·정산할 수 있는 수량·장비·재고) 재고를 움직여 승인 대기 기록을
     * 확정한다. 막히면 승인도 저장되지 않는다. 반려하면 기록을 반려로, 요청자가 거두면 거둠으로 남기고 재고는 그대로다(INV-62).
     */
    @EventListener
    public void onReviewDecided(ReviewDecided decided) {
        if (!ReviewRequests.EQUIVALENT_SETTLEMENT.equals(decided.requestType())
                || !ReviewRequests.TARGET_LOAN_DOCUMENT.equals(decided.targetType())) {
            return;
        }
        LoanDocument document = documents
                .findForUpdate(decided.targetId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (document.pendingSettlement() == null) {
            throw LoanMovementService.stateInvalid("승인 대기 중인 동급 모델 정산이 없습니다", document);
        }
        List<LoanSettlement> pending = settlements.lockPendingByLines(
                document.lines().stream().map(LoanLine::id).toList());
        if (!decided.approved()) {
            pending.forEach(p -> {
                if (decided.withdrawn()) {
                    p.withdraw(decided.reason(), decided.actorId());
                } else {
                    p.reject(decided.reason(), decided.actorId());
                }
            });
            document.releaseSettlement(decided.actorId());
            documents.saveAndFlush(document);
            settlements.saveAllAndFlush(pending);
            return;
        }
        LocalDate today = LocalDate.now(clock);
        Settle request =
                json.readValue(document.pendingSettlement(), Settle.class).on(today);
        List<LoanLine> lines = check(document, null, request, pending);
        UUID transactionId = move(document, lines, request, decided.requestId().toString(), false, decided.actorId());
        for (LoanSettlement settlement : pending) {
            settlement.approve(today, transactionId, decided.actorId());
            document.settle(
                    document.line(settlement.loanLineId()).orElseThrow(), settlement.quantity(), decided.actorId());
        }
        document.releaseSettlement(decided.actorId());
        documents.saveAndFlush(document);
        settlements.saveAllAndFlush(pending);
    }

    /**
     * 대차 문서(진행 중)·품목·정산할 수 있는 수량·자리·장비·(전환) 거래 문서를 본다.
     *
     * @param approving 승인하는 요청의 승인 대기 기록(정산할 수 있는 수량에서 빼지 않는다). 새 요청이면 비운다
     */
    private List<LoanLine> check(
            LoanDocument document, FulfillmentDocument trade, Settle request, List<LoanSettlement> approving) {
        if (document.status() != LoanStatus.OPEN) {
            throw LoanMovementService.stateInvalid("진행 중인 대차 문서만 정산합니다", document);
        }
        List<SettleLine> requested = request.lines();
        List<LoanLine> lines = IntStream.range(0, requested.size())
                .mapToObj(i -> document.line(requested.get(i).loanLineId())
                        .orElseThrow(() -> BusinessException.invalidField(
                                "lines[" + i + "].loanLineId", "NOT_FOUND", "이 대차 문서의 품목이 아닙니다")))
                .toList();
        Set<UUID> approvingIds = approving.stream().map(LoanSettlement::id).collect(Collectors.toSet());
        Map<UUID, Integer> held = new HashMap<>();
        for (LoanSettlement p : settlements.lockPendingByLines(
                lines.stream().map(LoanLine::id).distinct().toList())) {
            if (!approvingIds.contains(p.id())) {
                held.merge(p.loanLineId(), p.quantity(), Integer::sum);
            }
        }
        checkSettlable(lines, requested, held);
        SettlementKind kind = kind(document);
        for (int i = 0; i < requested.size(); i++) {
            SettleLine line = requested.get(i);
            boolean inStock = line.fromLocationId() != null;
            if (!inStock && kind != SettlementKind.CONVERT_BORROWED) {
                throw BusinessException.invalidField("lines[" + i + "].fromLocationId", "REQUIRED", "나가는 위치를 골라 주세요");
            }
            if (!inStock && !line.equipmentIds().isEmpty()) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].equipmentIds", "NOT_ALLOWED", "재고에 없는 것은 수량으로만 전환합니다");
            }
        }
        checkEquipment(document, kind, requested);
        if (document.settlementMethod() == SettlementMethod.CONVERT) {
            checkTrade(document, trade, lines, requested);
        } else if (trade != null) {
            throw BusinessException.invalidField("tradeDocumentId", "NOT_ALLOWED", "거래 전환 방식에서만 거래 문서를 고릅니다");
        }
        return lines;
    }

    /** 재고가 있는 줄을 처리한다({@link InventoryCommands#loanSettle}). 없으면(이미 내보낸 것의 전환뿐) null. */
    private UUID move(
            LoanDocument document,
            List<LoanLine> lines,
            Settle request,
            String requestId,
            boolean canCorrectRecords,
            UUID actorId) {
        SettlementKind kind = kind(document);
        List<SettleLine> requested = request.lines();
        List<LoanSettlementLine> ledgerLines = new ArrayList<>();
        for (int i = 0; i < requested.size(); i++) {
            SettleLine line = requested.get(i);
            if (line.fromLocationId() == null) {
                continue;
            }
            UUID product = lines.get(i).productId();
            UUID settled = settledProduct(lines.get(i), line);
            ledgerLines.add(new LoanSettlementLine(
                    kind == SettlementKind.REPAY ? settled : product,
                    line.fromLocationId(),
                    line.toLocationId(),
                    line.stockCondition(),
                    line.quantity(),
                    line.equipmentIds(),
                    line.serialNos(),
                    kind == SettlementKind.SETTLE_LENT && !settled.equals(product) ? settled : null));
        }
        if (ledgerLines.isEmpty()) {
            return null;
        }
        return inventory.loanSettle(
                new InventoryCommands.LoanSettlement(
                        kind, request.businessDate(), document.id(), document.partnerId(), request.note(), ledgerLines),
                requestId,
                canCorrectRecords,
                actorId);
    }

    /**
     * 동급 모델 요청을 승인 대기로 둔다. 검사: ① 현물 방식이 아님 400 {@code settledProductId NOT_ALLOWED} → 이미 승인 대기 중인 요청이 있음 {@code
     * LOAN_STATE_INVALID} → 제품(없음 400, 사용 중지 {@code PRODUCT_INACTIVE}, 시리얼 수) → 업무 날짜 → 승인자({@code reviewerId}).
     */
    private Settled hold(
            LoanDocument document, List<LoanLine> lines, Settle request, boolean canCorrectRecords, UUID actorId) {
        List<SettleLine> requested = request.lines();
        if (document.settlementMethod() != SettlementMethod.IN_KIND) {
            int i = IntStream.range(0, requested.size())
                    .filter(k -> !settledProduct(lines.get(k), requested.get(k))
                            .equals(lines.get(k).productId()))
                    .findFirst()
                    .orElseThrow();
            throw BusinessException.invalidField(
                    "lines[" + i + "].settledProductId", "NOT_ALLOWED", "동급 모델은 현물 정산에서만 고릅니다");
        }
        if (document.pendingSettlement() != null) {
            throw LoanMovementService.stateInvalid("승인 대기 중인 동급 모델 정산이 있습니다. 승인·반려된 뒤에 요청합니다", document);
        }
        SettlementKind kind = kind(document);
        // 동급 제품과(검사) 대차 품목 제품을(승인 요청 요약) 함께 잠근다
        Map<UUID, ProductSnapshot> productById = products.lockForStock(Stream.concat(
                        requested.stream().map(SettleLine::settledProductId).filter(id -> id != null),
                        lines.stream().map(LoanLine::productId))
                .distinct()
                .toList());
        for (int i = 0; i < requested.size(); i++) {
            SettleLine line = requested.get(i);
            UUID settled = settledProduct(lines.get(i), line);
            if (settled.equals(lines.get(i).productId())) {
                continue;
            }
            ProductSnapshot product = productById.get(settled);
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].settledProductId", "NOT_FOUND", "없는 제품입니다");
            }
            if (!product.active()) {
                throw new BusinessException(
                        ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
            }
            // 상환은 보내는 우리 장비가, 현물 회수는 받는 시리얼이 그 제품의 것이다
            int serials = kind == SettlementKind.REPAY
                    ? line.equipmentIds().size()
                    : line.serialNos().size();
            if (product.serialManaged() ? serials != line.quantity() : serials != 0) {
                String field = kind == SettlementKind.REPAY ? "equipmentIds" : "serialNos";
                throw BusinessException.invalidField(
                        "lines[" + i + "]." + field,
                        product.serialManaged() ? "COUNT_MISMATCH" : "NOT_SERIAL_MANAGED",
                        product.serialManaged() ? "수량만큼 시리얼(장비)을 넣어 주세요" : "시리얼 관리 제품이 아닙니다");
            }
        }
        businessDates.checkPosting(request.businessDate(), canCorrectRecords);
        reviews.checkReviewer(request.reviewerId());

        List<LoanSettlement> records = new ArrayList<>();
        // 승인자가 무엇을 무엇으로 바꾸는지 보게: "1번 A → B ×1"(같은 모델 줄은 "1번 A ×1")
        StringBuilder summary = new StringBuilder(document.loanNo()).append(" 동급 모델 정산:");
        for (int i = 0; i < requested.size(); i++) {
            SettleLine line = requested.get(i);
            LoanLine loanLine = lines.get(i);
            UUID settled = settledProduct(loanLine, line);
            summary.append(' ')
                    .append(loanLine.lineNo())
                    .append("번 ")
                    .append(productById.get(loanLine.productId()).itemCode());
            if (!settled.equals(loanLine.productId())) {
                summary.append(" → ").append(productById.get(settled).itemCode());
            }
            summary.append(" ×").append(line.quantity());
            if (line.equipmentIds().isEmpty()) {
                records.add(LoanSettlement.pending(
                        loanLine.id(),
                        request.businessDate(),
                        line.quantity(),
                        settled,
                        null,
                        request.note(),
                        actorId));
            } else {
                for (UUID equipmentId : line.equipmentIds()) {
                    records.add(LoanSettlement.pending(
                            loanLine.id(), request.businessDate(), 1, settled, equipmentId, request.note(), actorId));
                }
            }
        }
        UUID reviewRequestId = reviews.requestApproval(
                ReviewRequests.EQUIVALENT_SETTLEMENT,
                ReviewRequests.TARGET_LOAN_DOCUMENT,
                document.id(),
                summary.toString(),
                request.reviewerId(),
                null,
                actorId);
        records.forEach(record -> record.requestedIn(reviewRequestId));
        document.holdSettlement(json.writeValueAsString(request), actorId);
        documents.saveAndFlush(document);
        List<LoanSettlement> saved = settlements.saveAllAndFlush(records);
        return new Settled(saved.stream().map(LoanSettlement::id).toList(), null, reviewRequestId);
    }

    /** 동급 모델 줄이 있는지. */
    private static boolean equivalent(List<LoanLine> lines, List<SettleLine> requested) {
        return IntStream.range(0, requested.size())
                .anyMatch(i -> !settledProduct(lines.get(i), requested.get(i))
                        .equals(lines.get(i).productId()));
    }

    private static UUID settledProduct(LoanLine line, SettleLine requested) {
        return requested.settledProductId() == null ? line.productId() : requested.settledProductId();
    }

    /**
     * 처리 묶음이 없는 정산(이미 내보낸 것의 ② 전환)을 취소한다. 재고가 움직인 정산은 S-49 처리 취소로 되돌린다. 검사 순서: 정산 기록(없음·다른 문서 404, 확정이 아님
     * {@code LOAN_STATE_INVALID}, 처리 묶음이 있음 {@code REVERSAL_NOT_ALLOWED}) → 업무 날짜(정산 날짜, 마감·7일) → 거래 문서 처리 수량 되돌림. 마지막
     * 전환이면 거래 문서와의 연결도 푼다.
     */
    @Transactional
    public void cancel(UUID loanId, UUID settlementId, String reason, boolean canCorrectRecords, UUID actorId) {
        LoanSettlement found =
                settlements.findById(settlementId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        FulfillmentDocument trade = found.tradeDocumentId() == null
                ? null
                : trades.lock(found.tradeDocumentId()).orElse(null);
        LoanDocument document =
                documents.findForUpdate(loanId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        LoanSettlement settlement = settlements.lockById(settlementId).orElseThrow();
        LoanLine line =
                document.line(settlement.loanLineId()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (settlement.status() != SettlementStatus.POSTED) {
            throw LoanMovementService.stateInvalid("확정된 정산만 취소합니다", document);
        }
        if (settlement.transactionId() != null) {
            throw new BusinessException(
                    ErrorCode.REVERSAL_NOT_ALLOWED,
                    "재고가 움직인 정산은 처리 이력에서 그 처리를 취소합니다",
                    null,
                    Map.of("reason", "USE_TRANSACTION_REVERSAL", "transactionId", settlement.transactionId()));
        }
        businessDates.checkPosting(settlement.settledDate(), canCorrectRecords);
        if (trade != null) {
            trades.revert(
                    trade.id(),
                    LoanSettlementReversals.fulfillments(
                            trade, Map.of(settlement.settledProductId(), settlement.quantity())),
                    actorId);
        }
        if (trade != null && settlements.countPostedConversions(loanId) == 1) {
            document.unlinkConversion(actorId);
        }
        settlement.cancel(reason, actorId);
        document.settle(line, -settlement.quantity(), actorId);
        documents.saveAndFlush(document);
        settlements.saveAndFlush(settlement);
    }

    private static LoanSettlement posted(
            LoanDocument document,
            LoanLine line,
            Settle request,
            int quantity,
            UUID equipmentId,
            UUID transactionId,
            UUID tradeDocumentId,
            UUID actorId) {
        return LoanSettlement.posted(
                line.id(),
                request.businessDate(),
                document.settlementMethod(),
                quantity,
                line.productId(),
                equipmentId,
                transactionId,
                tradeDocumentId,
                request.note(),
                actorId);
    }

    /**
     * 대차 품목마다 요청 합이 정산할 수 있는 수량(받은·내보낸 수량 − 정산 수량 − 승인 대기 수량)을 넘으면 {@code LOAN_EXCEEDS_REMAINING}.
     *
     * @param held 품목별 승인 대기 수량
     */
    private static void checkSettlable(List<LoanLine> lines, List<SettleLine> requested, Map<UUID, Integer> held) {
        Map<LoanLine, Integer> sums = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            sums.merge(lines.get(i), requested.get(i).quantity(), Integer::sum);
        }
        sums.forEach((line, quantity) -> {
            int remaining = line.settlableQuantity() - held.getOrDefault(line.id(), 0);
            if (quantity > remaining) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("loanLineId", line.id());
                details.put("lineNo", line.lineNo());
                details.put("remainingQuantity", remaining);
                details.put("requested", quantity);
                throw new BusinessException(
                        ErrorCode.LOAN_EXCEEDS_REMAINING, "받거나 내보낸 것 중 정산하지 않은 수량을 넘습니다", "#89", details);
            }
        });
    }

    /** 상환 말고는 나가는 장비가 이 대차로 받거나 내보낸 것이어야 한다(상환은 우리 장비). */
    private void checkEquipment(LoanDocument document, SettlementKind kind, List<SettleLine> requested) {
        if (kind == SettlementKind.REPAY) {
            return;
        }
        List<UUID> all =
                requested.stream().flatMap(line -> line.equipmentIds().stream()).toList();
        if (all.isEmpty()) {
            return;
        }
        Set<UUID> moved = movements.receivedEquipment(document.id(), all);
        for (int i = 0; i < requested.size(); i++) {
            for (UUID equipmentId : requested.get(i).equipmentIds()) {
                if (!moved.contains(equipmentId)) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].equipmentIds",
                            "LOAN_MISMATCH",
                            document.direction() == LoanDirection.IN ? "이 대차로 받은 장비가 아닙니다" : "이 대차로 내보낸 장비가 아닙니다");
                }
            }
        }
    }

    /**
     * ② 전환의 거래 문서: 차입은 매입, 대여는 매출이고 그 업체의 확정 문서다. 한 대차 문서는 한 거래 문서로만 전환하고, 처음 쓰는 문서는 처리한 것이 없어야 한다(그 문서의 처리
     * 수량은 전환 수량만 센다, 점검 C9). 품목은 같은 제품이고 잔량 안이다.
     */
    private void checkTrade(
            LoanDocument document, FulfillmentDocument trade, List<LoanLine> lines, List<SettleLine> requested) {
        if (trade == null) {
            throw BusinessException.invalidField(
                    "tradeDocumentId",
                    "REQUIRED",
                    document.direction() == LoanDirection.IN ? "사들일 발주서를 골라 주세요" : "팔 매출서를 골라 주세요");
        }
        String expectedType = document.direction() == LoanDirection.IN ? "PURCHASE" : "SALES";
        if (!expectedType.equals(trade.tradeType())) {
            throw BusinessException.invalidField(
                    "tradeDocumentId",
                    "NOT_ALLOWED",
                    document.direction() == LoanDirection.IN ? "차입 전환은 발주서로 합니다" : "대여 전환은 매출서로 합니다");
        }
        if (!"CONFIRMED".equals(trade.status())) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID,
                    "확정된 문서로만 전환합니다",
                    null,
                    Map.of("tradeDocumentId", trade.id(), "status", trade.status()));
        }
        if (!document.partnerId().equals(trade.partnerId())) {
            throw BusinessException.invalidField("tradeDocumentId", "PARTNER_MISMATCH", "상대 업체의 문서가 아닙니다");
        }
        UUID linked = document.convertedTradeDocumentId();
        if (linked != null && !linked.equals(trade.id())) {
            throw BusinessException.invalidField("tradeDocumentId", "NOT_ALLOWED", "이 대차는 이미 다른 문서로 전환했습니다");
        }
        if (linked == null) {
            if (settlements.convertedByOther(trade.id(), document.id())) {
                throw BusinessException.invalidField("tradeDocumentId", "NOT_ALLOWED", "다른 대차의 전환 문서입니다");
            }
            if (trade.lines().stream().anyMatch(l -> l.fulfilled() > 0)) {
                throw new BusinessException(
                        ErrorCode.TRADE_DOCUMENT_HAS_PROCESSING,
                        "입고·납품한 것이 있는 문서로는 전환하지 않습니다. 전환용 문서를 새로 만듭니다",
                        null,
                        Map.of("tradeDocumentId", trade.id()));
            }
        }
        Map<UUID, FulfillmentLine> byId = new LinkedHashMap<>();
        trade.lines().forEach(l -> byId.put(l.id(), l));
        Map<UUID, Integer> sums = new LinkedHashMap<>();
        for (int i = 0; i < requested.size(); i++) {
            String field = "lines[" + i + "].tradeLineId";
            UUID tradeLineId = requested.get(i).tradeLineId();
            if (tradeLineId == null) {
                throw BusinessException.invalidField(field, "REQUIRED", "거래 문서의 품목을 골라 주세요");
            }
            FulfillmentLine tradeLine = byId.get(tradeLineId);
            if (tradeLine == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "그 거래 문서의 품목이 아닙니다");
            }
            if (!tradeLine.productId().equals(lines.get(i).productId())) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_MISMATCH,
                        "대차 품목과 거래 품목의 제품이 다릅니다",
                        null,
                        Map.of("line", i, "tradeLineId", tradeLineId));
            }
            sums.merge(tradeLineId, requested.get(i).quantity(), Integer::sum);
        }
        sums.forEach((id, quantity) -> {
            FulfillmentLine tradeLine = byId.get(id);
            if (tradeLine.closed() || quantity > tradeLine.remaining()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("tradeLineId", id);
                details.put("remainingQuantity", tradeLine.closed() ? 0 : tradeLine.remaining());
                details.put("requested", quantity);
                throw new BusinessException(
                        expectedType.equals("PURCHASE")
                                ? ErrorCode.RECEIPT_EXCEEDS_REMAINING
                                : ErrorCode.DELIVERY_EXCEEDS_REMAINING,
                        "거래 품목의 잔량을 넘습니다",
                        null,
                        details);
            }
        });
    }

    static SettlementKind kind(LoanDocument document) {
        boolean in = document.direction() == LoanDirection.IN;
        return switch (document.settlementMethod()) {
            case IN_KIND -> in ? SettlementKind.REPAY : SettlementKind.SETTLE_LENT;
            case CONVERT -> in ? SettlementKind.CONVERT_BORROWED : SettlementKind.CONVERT_LENT;
            case RETURN_ORIGINAL -> in ? SettlementKind.RETURN_BORROWED : SettlementKind.RETURN_LENT;
        };
    }
}
