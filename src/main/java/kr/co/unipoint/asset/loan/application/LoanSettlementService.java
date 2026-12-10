package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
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
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대차 정산 (API 목록 "대차 정산", 재고 원장 처리 규칙 13.2·13.3, #83). 문서의 정산 방식과 방향대로 재고를 처리하고({@link InventoryCommands#loanSettle})
 * 정산 기록을 남기고 품목의 정산 수량을 올린다. 모두 정산하면 정산 완료. 같은 모델만 받는다(동급 모델 승인은 ⑱-3b).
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

    LoanSettlementService(
            LoanDocumentRepository documents,
            LoanSettlementRepository settlements,
            LoanMovementQueries movements,
            InventoryCommands inventory,
            TradeFulfillments trades,
            BusinessDates businessDates) {
        this.documents = documents;
        this.settlements = settlements;
        this.movements = movements;
        this.inventory = inventory;
        this.trades = trades;
        this.businessDates = businessDates;
    }

    /** @param tradeDocumentId ② 전환이면 필수: 차입은 그 업체의 매입 문서, 대여는 매출 문서 */
    public record Settle(LocalDate businessDate, UUID tradeDocumentId, String note, List<SettleLine> lines) {}

    /**
     * @param fromLocationId 나가는 자리(상환: 자사 창고, 차입 반환: 자사 창고·수리처·고객사 현장, 대여 쪽: 그 업체의 대여처). 차입 전환은 재고에 있으면 그 자리,
     *     이미 내보냈으면(납품 등) 비운다
     * @param toLocationId 대여 회수·현물 회수에서 받을 자사 창고 위치
     * @param stockCondition 차입 반환·차입 전환에서 나가는 재고 상태. 비우면 정상
     * @param equipmentIds 시리얼 제품이면 나가는 장비(차입 상환은 우리 장비, 그 밖에는 이 대차로 받거나 내보낸 장비)
     * @param serialNos 현물 회수에서 받는 시리얼(시리얼 제품이면 수량만큼, 모르면 빈 값)
     * @param tradeLineId ② 전환이면 거래 문서의 품목
     */
    public record SettleLine(
            UUID loanLineId,
            int quantity,
            UUID fromLocationId,
            UUID toLocationId,
            StockCondition stockCondition,
            List<UUID> equipmentIds,
            List<String> serialNos,
            UUID tradeLineId) {

        public SettleLine {
            equipmentIds = equipmentIds == null ? List.of() : List.copyOf(equipmentIds);
            serialNos = serialNos == null ? List.of() : serialNos;
        }
    }

    /** @param transactionId 재고가 움직였으면 그 처리 묶음, 아니면 null */
    public record Settled(List<UUID> settlementIds, UUID transactionId) {}

    /**
     * 검사 순서: (전환) 거래 문서 잠금 → 대차 문서(없음 404, 진행 중이 아님 {@code LOAN_STATE_INVALID}) → 대차 품목(문서에 없음 400, 정산할 수 있는 수량(받은·내보낸
     * 수량 − 정산 수량) 초과 {@code LOAN_EXCEEDS_REMAINING}) → 자리·장비(비움 400, 이 대차로 받거나 내보낸 장비가 아님 {@code LOAN_MISMATCH}) → (전환)
     * 거래 문서(없음·구분·상태·업체·품목·잔량) → 재고 처리({@link InventoryCommands#loanSettle}). 재고가 움직이지 않는 정산은 업무 날짜만 본다.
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
        if (document.status() != LoanStatus.OPEN) {
            throw LoanMovementService.stateInvalid("진행 중인 대차 문서만 정산합니다", document);
        }
        List<SettleLine> requested = request.lines();
        List<LoanLine> lines = IntStream.range(0, requested.size())
                .mapToObj(i -> document.line(requested.get(i).loanLineId())
                        .orElseThrow(() -> BusinessException.invalidField(
                                "lines[" + i + "].loanLineId", "NOT_FOUND", "이 대차 문서의 품목이 아닙니다")))
                .toList();
        checkSettlable(lines, requested);
        SettlementKind kind = kind(document);
        boolean convert = document.settlementMethod() == SettlementMethod.CONVERT;
        List<Integer> ledgerLines = new ArrayList<>();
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
            if (inStock) {
                ledgerLines.add(i);
            }
        }
        checkEquipment(document, kind, requested);
        if (convert) {
            checkTrade(document, trade, lines, requested);
        } else if (trade != null) {
            throw BusinessException.invalidField("tradeDocumentId", "NOT_ALLOWED", "② 전환 방식에서만 거래 문서를 고릅니다");
        }

        UUID transactionId = null;
        if (!ledgerLines.isEmpty()) {
            transactionId = inventory.loanSettle(
                    new InventoryCommands.LoanSettlement(
                            kind,
                            request.businessDate(),
                            document.id(),
                            document.partnerId(),
                            request.note(),
                            ledgerLines.stream()
                                    .map(i -> {
                                        SettleLine line = requested.get(i);
                                        return new LoanSettlementLine(
                                                lines.get(i).productId(),
                                                line.fromLocationId(),
                                                line.toLocationId(),
                                                line.stockCondition(),
                                                line.quantity(),
                                                line.equipmentIds(),
                                                line.serialNos());
                                    })
                                    .toList()),
                    requestId,
                    canCorrectRecords,
                    actorId);
        } else {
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
        return new Settled(saved.stream().map(LoanSettlement::id).toList(), transactionId);
    }

    /**
     * 처리 묶음이 없는 정산(이미 내보낸 것의 ② 전환)을 취소한다. 재고가 움직인 정산은 S-49 처리 취소로 되돌린다. 검사 순서: 정산 기록(없음·다른 문서 404, 확정이 아님
     * {@code LOAN_STATE_INVALID}, 처리 묶음이 있음 {@code REVERSAL_NOT_ALLOWED}) → 업무 날짜(정산 날짜, 마감·7일) → 거래 문서 처리 수량 되돌림.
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

    /** 대차 품목마다 요청 합이 정산할 수 있는 수량(받은·내보낸 수량 − 정산 수량)을 넘으면 {@code LOAN_EXCEEDS_REMAINING}. */
    private static void checkSettlable(List<LoanLine> lines, List<SettleLine> requested) {
        Map<LoanLine, Integer> sums = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            sums.merge(lines.get(i), requested.get(i).quantity(), Integer::sum);
        }
        sums.forEach((line, quantity) -> {
            if (quantity > line.settlableQuantity()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("loanLineId", line.id());
                details.put("lineNo", line.lineNo());
                details.put("remainingQuantity", line.settlableQuantity());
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
                    document.direction() == LoanDirection.IN ? "사들일 매입 문서를 골라 주세요" : "팔 매출 문서를 골라 주세요");
        }
        String expectedType = document.direction() == LoanDirection.IN ? "PURCHASE" : "SALES";
        if (!expectedType.equals(trade.tradeType())) {
            throw BusinessException.invalidField(
                    "tradeDocumentId",
                    "NOT_ALLOWED",
                    document.direction() == LoanDirection.IN ? "차입 전환은 매입 문서로 합니다" : "대여 전환은 매출 문서로 합니다");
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
