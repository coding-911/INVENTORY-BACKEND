package kr.co.unipoint.asset.delivery.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Corrected;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Correction;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Receipt;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ReceiptLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주 입고 (API 목록 "발주 입고", 재고 원장 처리 규칙 8절, INV-26·27·28). delivery가 문서와 잔량을 보고 inventory가 RECEIPT 처리를 만든다. 한 문서의 여러
 * 품목을 한 번에, 잔량보다 적게(부분 입고) 넣을 수 있다. 모든 품목의 잔량이 0이 되면 문서가 완료된다.
 * 발주 예정 배정의 전환(#88)은 inventory가 원장을 쓰며 한다({@code StockAllocations#convertReceipt}).
 */
@Service
public class ReceiptService {

    static final String SOURCE_TRADE_DOCUMENT = "TRADE_DOCUMENT";

    private static final List<String> EXCESS_OPTIONS = List.of("INCREASE_ORDER", "UNPLANNED_RECEIPT", "REJECT");

    private final TradeFulfillments documents;
    private final InventoryCommands inventory;

    ReceiptService(TradeFulfillments documents, InventoryCommands inventory) {
        this.documents = documents;
        this.inventory = inventory;
    }

    /**
     * 검사 순서: 잔량 마감 권한(403)·사유(400) → 문서(없음 400, 매출 {@code TRADE_LINE_MISMATCH}, 작성 중 {@code TRADE_DOCUMENT_STATE_INVALID}, 완료·취소
     * {@code TRADE_LINE_CLOSED}) → 품목(문서에 없음 400, 마감 {@code TRADE_LINE_CLOSED}, 직납 {@code TRADE_LINE_MISMATCH}) → 잔량({@code
     * RECEIPT_EXCEEDS_REMAINING}) → 재고 처리(업무 날짜·제품·시리얼 수·위치·실사 잠금·시리얼 겹침, {@link InventoryCommands#receive}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @param canClose {@code CLOSING}이 있어야 잔량을 마감할 수 있다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID receive(
            ReceiptCommand command, String requestId, boolean canCorrectRecords, boolean canClose, UUID actorId) {
        return receive(command, requestId, canCorrectRecords, canClose, actorId, Map.of());
    }

    /**
     * 발주 입고 정정 (API 목록 "발주 입고 정정"). 원래 입고의 남은 줄을 모두 취소하고 같은 트랜잭션에서 {@code command}로 다시 입고한다({@link
     * InventoryCommands#correct}). 같은 문서면 잔량 마감된 품목과 완료된 문서에도 취소로 되돌린 수량까지 다시 넣을 수 있다.
     *
     * <p>검사 순서: 원래 입고(없음·입고 아님 404) → 처리 취소의 검사 → 발주 입고의 검사({@link #receive}).
     */
    @Transactional
    public Corrected correct(
            UUID transactionId,
            String reason,
            ReceiptCommand command,
            String requestId,
            boolean canCorrectRecords,
            boolean canClose,
            UUID actorId) {
        return inventory.correct(
                transactionId,
                "RECEIPT",
                reason,
                requestId,
                canCorrectRecords,
                false,
                actorId,
                correction -> receive(
                        command,
                        requestId,
                        canCorrectRecords,
                        canClose,
                        actorId,
                        sameDocument(correction, command.tradeDocumentId())));
    }

    /** 정정이 같은 문서에 다시 넣으면 거래 품목마다 취소로 되돌린 수량, 아니면 빈 값. */
    static Map<UUID, Integer> sameDocument(Correction correction, UUID tradeDocumentId) {
        return tradeDocumentId.equals(correction.sourceId()) ? correction.tradeLines() : Map.of();
    }

    /** @param correcting 정정이면 거래 품목마다 취소로 되돌린 수량. 그만큼은 마감된 품목·완료 문서에도 넣는다 */
    private UUID receive(
            ReceiptCommand command,
            String requestId,
            boolean canCorrectRecords,
            boolean canClose,
            UUID actorId,
            Map<UUID, Integer> correcting) {
        List<ReceiptCommand.Line> lines = command.lines();
        for (int i = 0; i < lines.size(); i++) {
            String reason = lines.get(i).closeReason();
            if (reason != null && !canClose) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "잔량 마감은 마감 권한이 있어야 합니다", null, null);
            }
        }
        FulfillmentDocument document = documents
                .lock(command.tradeDocumentId())
                .orElseThrow(() -> BusinessException.invalidField("tradeDocumentId", "NOT_FOUND", "없는 문서입니다"));
        checkDocument(document, !correcting.isEmpty());
        Map<UUID, FulfillmentLine> lineById =
                document.lines().stream().collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
        Map<UUID, Integer> requested = new LinkedHashMap<>();
        Map<UUID, String> closeReasons = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            ReceiptCommand.Line line = lines.get(i);
            FulfillmentLine tradeLine = lineById.get(line.tradeLineId());
            if (tradeLine == null) {
                throw BusinessException.invalidField("lines[" + i + "].tradeLineId", "NOT_FOUND", "이 문서의 품목이 아닙니다");
            }
            if (tradeLine.closed() && !correcting.containsKey(tradeLine.id())) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_CLOSED,
                        "잔량 마감된 품목입니다",
                        "INV-28",
                        Map.of("tradeLineId", tradeLine.id(), "lineNo", tradeLine.lineNo()));
            }
            if (tradeLine.direct()) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_MISMATCH,
                        "직납 품목은 창고로 입고하지 않습니다",
                        "INV-27",
                        Map.of("tradeLineId", tradeLine.id(), "lineNo", tradeLine.lineNo()));
            }
            requested.merge(tradeLine.id(), line.quantity(), Integer::sum);
            if (line.closeReason() != null) {
                closeReasons.put(tradeLine.id(), line.closeReason());
            }
        }
        for (Map.Entry<UUID, Integer> e : requested.entrySet()) {
            FulfillmentLine tradeLine = lineById.get(e.getKey());
            int remaining = tradeLine.remaining() + (tradeLine.closed() ? correcting.get(tradeLine.id()) : 0);
            if (e.getValue() > remaining) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("tradeLineId", tradeLine.id());
                details.put("lineNo", tradeLine.lineNo());
                details.put("remaining", remaining);
                details.put("requested", e.getValue());
                details.put("options", EXCESS_OPTIONS);
                throw new BusinessException(ErrorCode.RECEIPT_EXCEEDS_REMAINING, null, "INV-26", details);
            }
        }

        Receipt receipt = new Receipt(
                command.businessDate(),
                SOURCE_TRADE_DOCUMENT,
                document.id(),
                document.partnerId(),
                command.referenceNo(),
                command.note(),
                lines.stream()
                        .map(line -> new ReceiptLine(
                                line.tradeLineId(),
                                lineById.get(line.tradeLineId()).productId(),
                                line.locationId(),
                                line.stockCondition(),
                                line.quantity(),
                                line.serialNos(),
                                line.replacesEquipmentIds()))
                        .toList());
        UUID transactionId = inventory.receive(receipt, requestId, canCorrectRecords, actorId);
        documents.record(
                document.id(),
                requested.entrySet().stream()
                        .map(e -> new LineFulfillment(e.getKey(), e.getValue(), closeReasons.get(e.getKey())))
                        .toList(),
                transactionId,
                actorId);
        return transactionId;
    }

    /** 확정된 매입·선발주 문서에만 입고한다(INV-28). */
    private static void checkDocument(FulfillmentDocument document, boolean correcting) {
        if ("SALES".equals(document.tradeType())) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "발주서·선발주에만 입고할 수 있습니다",
                    "INV-27",
                    Map.of("tradeDocumentId", document.id()));
        }
        switch (document.status()) {
            case "CONFIRMED" -> {}
            case "COMPLETED" -> {
                if (!correcting) {
                    throw closedDocument(document);
                }
            }
            case "DRAFT" ->
                throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "확정된 문서에만 입고할 수 있습니다", null, null);
            default -> throw closedDocument(document);
        }
    }

    private static BusinessException closedDocument(FulfillmentDocument document) {
        return new BusinessException(
                ErrorCode.TRADE_LINE_CLOSED,
                "완료·취소된 문서에는 입고할 수 없습니다",
                "INV-28",
                Map.of("tradeDocumentId", document.id(), "status", document.status()));
    }
}
