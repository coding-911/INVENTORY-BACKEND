package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryLine;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturn;
import kr.co.unipoint.asset.delivery.domain.DeliveryReturnRepository;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;
import kr.co.unipoint.asset.delivery.domain.ReturnTargets;
import kr.co.unipoint.asset.delivery.domain.ReturnTargets.Target;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.CustomerReturn;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Exchange;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ExchangeItem;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.ReturnLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SupplierReturn;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SupplierReturnLine;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 고객 반품 받기·교체해 주기·공급사에 반품 (API 목록, 재고 원장 처리 규칙 5.1·5.3·5.5). delivery가 납품·매출·매입 문서를 보고 inventory가 처리 묶음을 만든
 * 뒤, 같은 트랜잭션에서 납품 품목의 반품 수량·반품 기록·문서 수량을 바꾼다. 처리 취소는 {@link DeliveryTransactionReversals}가 되돌린다.
 */
@Service
public class ReturnService {

    static final String EXCHANGE_REQUEST = "EXCHANGE_REQUEST";
    static final String REFUND = "REFUND";
    static final String SOURCE_STOCK_TRANSACTION = "STOCK_TRANSACTION";

    private final InventoryCommands inventory;
    private final TradeFulfillments documents;
    private final DeliveryRepository deliveries;
    private final DeliveryReturnRepository returns;
    private final ReturnTargets targets;

    ReturnService(
            InventoryCommands inventory,
            TradeFulfillments documents,
            DeliveryRepository deliveries,
            DeliveryReturnRepository returns,
            ReturnTargets targets) {
        this.inventory = inventory;
        this.documents = documents;
        this.deliveries = deliveries;
        this.returns = returns;
        this.targets = targets;
    }

    /**
     * 고객 반품 받기. 시리얼 장비는 장비만 고르고(납품 품목은 시스템이 찾는다: 그 장비의 품목, 교체해 준 장비면 원래 장비의 품목, 기준일 이전 납품이면 없음), 수량
     * 제품은 납품 품목과 수량을 고른다. 한 번에 한 프로젝트·납품처의 것만 받는다. 돌아온 물건은 받을 위치에 검수 대기로 들어가고, 납품 품목의 반품 수량이 늘고, 매출
     * 품목의 처리 수량이 준다(잔량 마감된 품목은 마감 그대로).
     *
     * <p>검사 순서: 납품 품목(없음·취소된 회차 400) → 프로젝트·납품처가 섞임 400 → inventory 검사({@link InventoryCommands#customerReturn}) →
     * 반품 수량({@code RETURN_EXCEEDS_DELIVERED}).
     *
     * @return 만든 CUSTOMER_RETURN 처리 묶음 id
     */
    @Transactional
    public UUID customerReturn(
            CustomerReturnCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        List<CustomerReturnCommand.Line> lines = command.lines();
        Map<UUID, Target> byEquipment = targets.forEquipment(lines.stream()
                .map(CustomerReturnCommand.Line::equipmentId)
                .filter(Objects::nonNull)
                .toList());
        Map<UUID, UUID> deliveryOfLine = targets.deliveriesOf(lines.stream()
                .map(CustomerReturnCommand.Line::deliveryLineId)
                .filter(Objects::nonNull)
                .toList());
        Map<UUID, Delivery> lockedDeliveries = new TreeMap<>();
        for (CustomerReturnCommand.Line line : lines) {
            UUID deliveryId = line.equipmentId() != null
                    ? targetOf(byEquipment, line.equipmentId()).deliveryId()
                    : deliveryOfLine.get(line.deliveryLineId());
            if (deliveryId != null) {
                lockedDeliveries.put(deliveryId, null);
            }
        }
        lockedDeliveries.replaceAll(
                (id, ignored) -> deliveries.findForUpdate(id).orElseThrow());

        UUID projectId = null;
        UUID customerId = null;
        List<Resolved> resolved = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            CustomerReturnCommand.Line line = lines.get(i);
            String field = "lines[" + i + "]";
            Resolved r;
            if (line.equipmentId() != null) {
                Target target = targetOf(byEquipment, line.equipmentId());
                Delivery delivery = target.deliveryId() == null ? null : lockedDeliveries.get(target.deliveryId());
                DeliveryLine deliveryLine = delivery == null ? null : delivery.findLine(target.deliveryLineId());
                r = new Resolved(
                        field,
                        delivery,
                        deliveryLine,
                        target.projectId(),
                        target.customerId(),
                        target.productId(),
                        line.equipmentId(),
                        1);
            } else {
                UUID deliveryId = deliveryOfLine.get(line.deliveryLineId());
                if (deliveryId == null) {
                    throw BusinessException.invalidField(field + ".deliveryLineId", "NOT_FOUND", "없는 납품 품목입니다");
                }
                Delivery delivery = lockedDeliveries.get(deliveryId);
                DeliveryLine deliveryLine = delivery.findLine(line.deliveryLineId());
                if (deliveryLine.equipmentId() != null) {
                    throw BusinessException.invalidField(field + ".deliveryLineId", "SERIAL_LINE", "시리얼 장비는 장비로 고릅니다");
                }
                r = new Resolved(
                        field,
                        delivery,
                        deliveryLine,
                        delivery.projectId(),
                        delivery.customerPartnerId(),
                        deliveryLine.productId(),
                        null,
                        line.quantity());
            }
            if (r.delivery() != null && r.delivery().status() != DeliveryStatus.POSTED) {
                throw BusinessException.invalidField(field, "CANCELLED", "취소된 납품입니다");
            }
            if (i == 0) {
                projectId = r.projectId();
                customerId = r.customerId();
            } else if (!Objects.equals(projectId, r.projectId()) || !Objects.equals(customerId, r.customerId())) {
                throw BusinessException.invalidField(field, "MIXED_PROJECT", "한 번에 한 프로젝트·납품처의 반품만 받습니다");
            }
            resolved.add(r);
        }

        Map<UUID, FulfillmentDocument> salesDocuments =
                documents
                        .lockByLines(resolved.stream()
                                .map(Resolved::salesLineId)
                                .filter(Objects::nonNull)
                                .toList())
                        .stream()
                        .collect(Collectors.toMap(FulfillmentDocument::id, Function.identity()));

        UUID transactionId = inventory.customerReturn(
                new CustomerReturn(
                        command.businessDate(),
                        projectId,
                        customerId,
                        command.locationId(),
                        command.reason(),
                        command.note(),
                        resolved.stream()
                                .map(r -> new ReturnLine(
                                        r.salesLineId(),
                                        r.productId(),
                                        r.quantity(),
                                        r.equipmentId(),
                                        r.delivery() == null
                                                ? null
                                                : r.delivery().transactionId(),
                                        r.field()))
                                .toList()),
                requestId,
                canCorrectRecords,
                actorId);

        List<DeliveryReturn> saved = new ArrayList<>();
        Map<UUID, Map<UUID, Integer>> reverting = new LinkedHashMap<>();
        for (Resolved r : resolved) {
            if (r.deliveryLine() != null) {
                r.delivery().returnLine(r.deliveryLine().id(), r.quantity(), actorId);
                if (r.salesLineId() != null) {
                    reverting
                            .computeIfAbsent(r.delivery().salesDocumentId(), k -> new LinkedHashMap<>())
                            .merge(r.salesLineId(), r.quantity(), Integer::sum);
                }
            }
            saved.add(DeliveryReturn.of(
                    r.deliveryLine() == null ? null : r.deliveryLine().id(),
                    r.equipmentId(),
                    r.quantity(),
                    command.businessDate(),
                    transactionId,
                    command.reason(),
                    actorId));
        }
        lockedDeliveries.values().forEach(deliveries::saveAndFlush);
        reverting.forEach((documentId, byLine) -> {
            if (salesDocuments.containsKey(documentId)) {
                documents.revert(documentId, fulfillments(byLine), actorId);
            }
        });
        returns.saveAllAndFlush(saved);
        return transactionId;
    }

    /**
     * 교체해 주기. 매출 문서·납품 품목은 바꾸지 않는다(같은 수량을 같은 납품처에 그대로 둔다, 재고 원장 처리 규칙 5.5). 검사와 오류는 {@link
     * InventoryCommands#exchange}.
     *
     * @return 만든 EXCHANGE 처리 묶음 id
     */
    @Transactional
    public UUID exchange(ExchangeCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        return inventory.exchange(
                new Exchange(
                        command.businessDate(),
                        command.reason(),
                        command.note(),
                        command.items().stream()
                                .map(item -> new ExchangeItem(
                                        item.returnedEquipmentId(),
                                        item.receiveLocationId(),
                                        item.replacementEquipmentId(),
                                        item.warrantyStart(),
                                        item.warrantyEnd()))
                                .toList()),
                requestId,
                canCorrectRecords,
                actorId);
    }

    /**
     * 공급사에 반품. 출처는 매입·선발주 문서 하나 또는 발주 외 입고 처리 하나다. 문서면 그 품목으로 들어와 남은 수량까지, 발주 외 입고면 그 입고로 들어와 남은 수량까지
     * 돌려보낸다. 사유 코드가 교환 요청이면 품목의 처리 수량이 줄어 잔량이 다시 생기고(다시 받는다), 환불이면 품목 수량과 처리 수량이 함께 준다(문서 변경 이력).
     * 발주 외 입고는 문서가 없으므로 문서를 바꾸지 않는다.
     *
     * <p>검사 순서: 출처(문서: 없음 400, 매입·선발주가 아님 {@code TRADE_LINE_MISMATCH}, 확정·완료가 아님 {@code TRADE_DOCUMENT_STATE_INVALID}) →
     * 품목(문서에 없음 400, 직납 {@code TRADE_LINE_MISMATCH}, 교환 요청인데 잔량 마감 {@code TRADE_LINE_CLOSED}, 환불로 품목 수량이 0이 됨 400) →
     * inventory 검사({@link InventoryCommands#supplierReturn}).
     *
     * @return 만든 SUPPLIER_RETURN 처리 묶음 id
     */
    @Transactional
    public UUID supplierReturn(
            SupplierReturnCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        if (command.purchaseDocumentId() == null) {
            return inventory.supplierReturn(
                    new SupplierReturn(
                            command.businessDate(),
                            SOURCE_STOCK_TRANSACTION,
                            command.unplannedReceiptId(),
                            null,
                            command.reasonCode(),
                            command.reason(),
                            command.note(),
                            command.lines().stream()
                                    .map(line -> new SupplierReturnLine(
                                            null,
                                            line.productId(),
                                            line.locationId(),
                                            line.stockCondition(),
                                            line.quantity(),
                                            line.equipmentIds()))
                                    .toList()),
                    requestId,
                    canCorrectRecords,
                    actorId);
        }
        FulfillmentDocument document = documents
                .lock(command.purchaseDocumentId())
                .orElseThrow(() -> BusinessException.invalidField("purchaseDocumentId", "NOT_FOUND", "없는 문서입니다"));
        if (!"PURCHASE".equals(document.tradeType()) && !"PRE_ORDER".equals(document.tradeType())) {
            throw new BusinessException(ErrorCode.TRADE_LINE_MISMATCH, "매입·선발주 문서만 공급사에 반품합니다", null, null);
        }
        if (!"CONFIRMED".equals(document.status()) && !"COMPLETED".equals(document.status())) {
            throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "확정·완료된 문서에서만 반품합니다", null, null);
        }
        Map<UUID, FulfillmentLine> lineById =
                document.lines().stream().collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
        boolean refund = REFUND.equals(command.reasonCode());
        Map<UUID, Integer> requested = new LinkedHashMap<>();
        List<SupplierReturnLine> lines = new ArrayList<>();
        for (int i = 0; i < command.lines().size(); i++) {
            SupplierReturnCommand.Line line = command.lines().get(i);
            FulfillmentLine tradeLine = line.tradeLineId() == null ? null : lineById.get(line.tradeLineId());
            if (tradeLine == null) {
                throw BusinessException.invalidField("lines[" + i + "].tradeLineId", "NOT_FOUND", "이 문서의 품목이 아닙니다");
            }
            if (tradeLine.direct()) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_MISMATCH,
                        "직납 품목은 창고에 들어오지 않아 공급사 반품을 하지 않습니다",
                        "INV-27",
                        Map.of("tradeLineId", tradeLine.id(), "lineNo", tradeLine.lineNo()));
            }
            if (!refund && tradeLine.closed()) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_CLOSED,
                        "잔량 마감된 품목은 교환 요청으로 반품할 수 없습니다",
                        "INV-28",
                        Map.of("tradeLineId", tradeLine.id(), "lineNo", tradeLine.lineNo()));
            }
            requested.merge(tradeLine.id(), line.quantity(), Integer::sum);
            lines.add(new SupplierReturnLine(
                    tradeLine.id(),
                    tradeLine.productId(),
                    line.locationId(),
                    line.stockCondition(),
                    line.quantity(),
                    line.equipmentIds()));
        }
        if (refund) {
            for (Map.Entry<UUID, Integer> e : requested.entrySet()) {
                FulfillmentLine tradeLine = lineById.get(e.getKey());
                if (e.getValue() >= tradeLine.quantity()) {
                    throw BusinessException.invalidField(
                            "lines", "REFUND_WHOLE_LINE", "품목 수량 전체를 환불할 수 없습니다. 문서를 고치거나 취소합니다");
                }
            }
        }
        UUID transactionId = inventory.supplierReturn(
                new SupplierReturn(
                        command.businessDate(),
                        ReceiptService.SOURCE_TRADE_DOCUMENT,
                        document.id(),
                        document.partnerId(),
                        command.reasonCode(),
                        command.reason(),
                        command.note(),
                        lines),
                requestId,
                canCorrectRecords,
                actorId);
        List<LineFulfillment> changed = fulfillments(requested);
        if (refund) {
            documents.refund(document.id(), changed, command.reason(), actorId);
        } else {
            documents.revert(document.id(), changed, actorId);
        }
        return transactionId;
    }

    private static Target targetOf(Map<UUID, Target> byEquipment, UUID equipmentId) {
        Target target = byEquipment.get(equipmentId);
        if (target == null) {
            throw new BusinessException(
                    ErrorCode.EQUIPMENT_STATE_INVALID, null, "INV-21", Map.of("equipmentIds", List.of(equipmentId)));
        }
        return target;
    }

    private static List<LineFulfillment> fulfillments(Map<UUID, Integer> byLine) {
        return byLine.entrySet().stream()
                .map(e -> new LineFulfillment(e.getKey(), e.getValue(), null))
                .toList();
    }

    /** 요청 줄 하나를 납품 품목까지 찾은 것. 납품 기록이 없으면 회차·품목이 null. */
    private record Resolved(
            String field,
            Delivery delivery,
            DeliveryLine deliveryLine,
            UUID projectId,
            UUID customerId,
            UUID productId,
            UUID equipmentId,
            int quantity) {

        UUID salesLineId() {
            return deliveryLine == null ? null : deliveryLine.salesLineId();
        }
    }

    /**
     * @param locationId 받을 자사 창고 위치
     */
    public record CustomerReturnCommand(
            LocalDate businessDate, UUID locationId, String reason, String note, List<Line> lines) {

        /**
         * @param equipmentId 시리얼 장비면 그 장비(수량 1)
         * @param deliveryLineId 수량 제품이면 돌려받을 납품 품목
         */
        public record Line(UUID equipmentId, UUID deliveryLineId, int quantity) {}
    }

    public record ExchangeCommand(LocalDate businessDate, String reason, String note, List<Item> items) {

        public record Item(
                UUID returnedEquipmentId,
                UUID receiveLocationId,
                UUID replacementEquipmentId,
                LocalDate warrantyStart,
                LocalDate warrantyEnd) {}
    }

    /**
     * @param purchaseDocumentId 매입·선발주 문서. 발주 외 입고면 null
     * @param unplannedReceiptId 발주 외 입고 처리. 문서면 null
     * @param reasonCode {@code EXCHANGE_REQUEST}·{@code REFUND}
     */
    public record SupplierReturnCommand(
            LocalDate businessDate,
            UUID purchaseDocumentId,
            UUID unplannedReceiptId,
            String reasonCode,
            String reason,
            String note,
            List<Line> lines) {

        /**
         * @param tradeLineId 문서 품목. 발주 외 입고면 null
         * @param productId 발주 외 입고의 제품. 문서면 null(품목의 제품)
         */
        public record Line(
                UUID tradeLineId,
                UUID productId,
                UUID locationId,
                StockCondition stockCondition,
                int quantity,
                List<UUID> equipmentIds) {}
    }
}
