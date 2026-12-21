package kr.co.unipoint.asset.delivery.application;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.api.DirectLoanLines;
import kr.co.unipoint.asset.delivery.api.DirectLoanLines.LoanTake;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryLine;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import kr.co.unipoint.asset.delivery.domain.DeliveryRoute;
import kr.co.unipoint.asset.delivery.domain.DeliveryStatus;
import kr.co.unipoint.asset.equipment.api.DirectDeliveries;
import kr.co.unipoint.asset.equipment.api.DirectDeliveries.Delivered;
import kr.co.unipoint.asset.equipment.api.DirectDeliveries.DirectSerial;
import kr.co.unipoint.asset.inventory.api.BusinessDates;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 현장 직납과 그 취소 (API 목록 "현장 직납 기록", "직납 회차 취소", WH-08, INV-26·34). 공급사가 고객사 현장으로 바로 보낸 물건이라 창고 재고·원장은 그대로
 * 두고(inventory를 부르지 않는다), 납품 회차(직납)와 매출·발주 품목의 처리 수량, 시리얼 장비(납품 완료)만 바꾼다. 차입 직납은 발주 품목 대신 대차 품목에
 * 잇고 그 받은 수량을 올린다({@link DirectLoanLines}, loan 구현). 장비는 빌려준 업체 소유다.
 */
@Service
public class DirectDeliveryService {

    private static final Set<String> PURCHASE_TYPES = Set.of("PURCHASE", "PRE_ORDER");

    private final TradeFulfillments documents;
    private final BusinessDates dates;
    private final ProductLookup products;
    private final DirectDeliveries equipment;
    private final DeliveryRepository deliveries;
    private final ObjectProvider<DirectLoanLines> loans;
    private final ProjectLookup projects;

    DirectDeliveryService(
            TradeFulfillments documents,
            BusinessDates dates,
            ProductLookup products,
            DirectDeliveries equipment,
            DeliveryRepository deliveries,
            ObjectProvider<DirectLoanLines> loans,
            ProjectLookup projects) {
        this.documents = documents;
        this.dates = dates;
        this.products = products;
        this.equipment = equipment;
        this.deliveries = deliveries;
        this.loans = loans;
        this.projects = projects;
    }

    /**
     * 검사 순서: 발주·대차 품목 중 하나만(둘 다·둘 다 없음 400) → 문서·품목(매출 문서 없음·품목이 그 문서에 없음·발주 품목 없음 400, 매출·매입이 아님·창고
     * 경유·제품이 다름·다른 프로젝트(스탁 아님)의 발주 {@code TRADE_LINE_MISMATCH}, 작성 중 {@code TRADE_DOCUMENT_STATE_INVALID}, 완료·취소 문서·마감 품목 {@code
     * TRADE_LINE_CLOSED}) → 잔량(매출·발주 {@code DELIVERY_EXCEEDS_REMAINING}) → 대차 품목({@link DirectLoanLines#take}) → 제품(없음 400)·시리얼 수({@code SERIAL_COUNT_MISMATCH}) → 업무 날짜 → 시리얼 겹침({@code
     * SERIAL_DUPLICATE}).
     *
     * @return 만든 납품 회차 id
     */
    @Transactional
    public UUID deliver(DirectDeliveryCommand command, boolean canCorrectRecords, UUID actorId) {
        List<DirectDeliveryCommand.Line> lines = command.lines();
        for (int i = 0; i < lines.size(); i++) {
            DirectDeliveryCommand.Line line = lines.get(i);
            if ((line.purchaseLineId() == null) == (line.loanLineId() == null)) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].purchaseLineId", "ONE_SOURCE", "발주 품목과 대차 품목 중 하나만 고릅니다");
            }
        }
        Map<UUID, FulfillmentDocument> locked = lock(lines.stream()
                .flatMap(l -> Stream.of(l.salesLineId(), l.purchaseLineId()))
                .toList());
        FulfillmentDocument sales = locked.get(command.salesDocumentId());
        if (sales == null) {
            if (documents.lock(command.salesDocumentId()).isEmpty()) {
                throw BusinessException.invalidField("salesDocumentId", "NOT_FOUND", "없는 문서입니다");
            }
            throw notLineOf(0);
        }
        checkSales(sales);
        Map<UUID, FulfillmentLine> salesLines = linesOf(sales);
        Map<UUID, FulfillmentDocument> purchaseDocByLine = new LinkedHashMap<>();
        locked.values().stream()
                .filter(d -> !d.id().equals(sales.id()))
                .forEach(d -> d.lines().forEach(l -> purchaseDocByLine.put(l.id(), d)));

        Map<UUID, Integer> salesRequested = new LinkedHashMap<>();
        Map<UUID, Integer> purchaseRequested = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            DirectDeliveryCommand.Line line = lines.get(i);
            FulfillmentLine salesLine = salesLines.get(line.salesLineId());
            if (salesLine == null) {
                throw notLineOf(i);
            }
            checkLine(salesLine, "직납");
            salesRequested.merge(salesLine.id(), line.quantity(), Integer::sum);
            if (line.loanLineId() != null) {
                continue;
            }
            FulfillmentDocument purchase = purchaseDocByLine.get(line.purchaseLineId());
            if (purchase == null) {
                throw BusinessException.invalidField("lines[" + i + "].purchaseLineId", "NOT_FOUND", "없는 발주 품목입니다");
            }
            checkPurchase(purchase, sales);
            FulfillmentLine purchaseLine = linesOf(purchase).get(line.purchaseLineId());
            checkLine(purchaseLine, "직납");
            if (!purchaseLine.productId().equals(salesLine.productId())) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_MISMATCH,
                        "매출 품목과 발주 품목의 제품이 다릅니다",
                        "INV-26",
                        Map.of("line", i, "salesLineId", salesLine.id(), "purchaseLineId", purchaseLine.id()));
            }
            purchaseRequested.merge(purchaseLine.id(), line.quantity(), Integer::sum);
        }
        salesRequested.forEach((id, quantity) -> checkRemaining(sales, salesLines.get(id), quantity));
        purchaseRequested.forEach((id, quantity) -> {
            FulfillmentDocument purchase = purchaseDocByLine.get(id);
            checkRemaining(purchase, linesOf(purchase).get(id), quantity);
        });
        Map<UUID, UUID> lenderByLoanLine = takeLoans(lines, salesLines);

        Map<UUID, ProductSnapshot> productById = products.lockForStock(salesRequested.keySet().stream()
                .map(id -> salesLines.get(id).productId())
                .distinct()
                .toList());
        for (int i = 0; i < lines.size(); i++) {
            DirectDeliveryCommand.Line line = lines.get(i);
            ProductSnapshot product =
                    productById.get(salesLines.get(line.salesLineId()).productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].salesLineId", "NOT_FOUND", "없는 제품입니다");
            }
            int serials = line.serialNos().size();
            if (product.serialManaged() ? serials != line.quantity() : serials != 0) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("line", i);
                details.put("quantity", line.quantity());
                details.put("serialCount", serials);
                throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
            }
        }
        dates.checkPosting(command.deliveryDate(), canCorrectRecords);

        String number = IssueService.DELIVERY_NUMBER.formatted(
                command.deliveryDate().format(DateTimeFormatter.BASIC_ISO_DATE), deliveries.nextNumber());
        Delivery delivery = deliveries.saveAndFlush(Delivery.direct(
                number,
                sales.projectId(),
                sales.id(),
                sales.partnerId(),
                command.deliveryDate(),
                command.place(),
                command.note(),
                actorId));
        List<DirectSerial> serials = new ArrayList<>();
        for (DirectDeliveryCommand.Line line : lines) {
            UUID productId = salesLines.get(line.salesLineId()).productId();
            UUID lenderId = line.loanLineId() == null ? null : lenderByLoanLine.get(line.loanLineId());
            line.serialNos().forEach(serial -> serials.add(new DirectSerial(productId, serial, lenderId)));
        }
        List<UUID> equipmentIds = equipment.deliver(
                serials,
                new Delivered(delivery.id(), sales.projectId(), sales.partnerId(), command.deliveryDate()),
                actorId);
        int next = 0;
        for (DirectDeliveryCommand.Line line : lines) {
            UUID productId = salesLines.get(line.salesLineId()).productId();
            if (line.serialNos().isEmpty()) {
                delivery.addDirectLine(
                        productId, line.quantity(), line.salesLineId(), line.purchaseLineId(), line.loanLineId(), null);
            } else {
                for (int k = 0; k < line.quantity(); k++) {
                    delivery.addDirectLine(
                            productId,
                            1,
                            line.salesLineId(),
                            line.purchaseLineId(),
                            line.loanLineId(),
                            equipmentIds.get(next++));
                }
            }
        }
        deliveries.saveAndFlush(delivery);

        documents.record(sales.id(), fulfillments(salesRequested), null, actorId);
        purchaseRequested.keySet().stream()
                .map(purchaseDocByLine::get)
                .distinct()
                .forEach(purchase -> documents.record(
                        purchase.id(), fulfillments(onlyLinesOf(purchase, purchaseRequested)), null, actorId));
        return delivery.id();
    }

    /**
     * 직납 회차를 취소한다. 회차와 품목은 남기고(취소, 사유), 매출·발주 품목의 처리 수량과 대차 품목의 받은 수량을 되돌리고, 장비는 받은 적이 없는 기록(입고 취소)으로 끝낸다. 날짜 규칙은
     * 원래 납품일로 본다.
     *
     * <p>검사 순서: 회차(없음 404) → version({@code VERSION_CONFLICT}) → 상태({@code REVERSAL_NOT_ALLOWED}: 창고 출고 {@code
     * NOT_DIRECT}, 이미 취소 {@code ALREADY_REVERSED}, 반품 있음 {@code RETURNED}) → 업무 날짜 → 장비({@code EQUIPMENT_CHANGED}).
     */
    @Transactional
    public void cancel(UUID deliveryId, int version, String reason, boolean canCorrectRecords, UUID actorId) {
        Delivery delivery =
                deliveries.findForUpdate(deliveryId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        delivery.checkVersion(version);
        if (delivery.route() != DeliveryRoute.DIRECT) {
            throw notCancellable("NOT_DIRECT", "창고 출고는 처리 이력에서 처리 취소로 취소합니다");
        }
        if (delivery.status() == DeliveryStatus.CANCELLED) {
            throw notCancellable("ALREADY_REVERSED", "이미 취소된 회차입니다");
        }
        List<DeliveryLine> lines = delivery.lines();
        if (lines.stream().anyMatch(l -> l.returnedQuantity() > 0)) {
            throw notCancellable("RETURNED", "반품을 받은 회차는 취소할 수 없습니다");
        }
        dates.checkPosting(delivery.deliveryDate(), canCorrectRecords);

        Map<UUID, FulfillmentDocument> locked = lock(lines.stream()
                .flatMap(l -> Stream.of(l.salesLineId(), l.purchaseLineId()))
                .toList());
        equipment.cancel(
                lines.stream()
                        .map(DeliveryLine::equipmentId)
                        .filter(id -> id != null)
                        .toList(),
                delivery.deliveryDate(),
                delivery.id(),
                reason.strip(),
                actorId);
        Map<UUID, Integer> byLine = new LinkedHashMap<>();
        Map<UUID, Integer> byLoanLine = new LinkedHashMap<>();
        for (DeliveryLine line : lines) {
            byLine.merge(line.salesLineId(), line.quantity(), Integer::sum);
            if (line.purchaseLineId() != null) {
                byLine.merge(line.purchaseLineId(), line.quantity(), Integer::sum);
            }
            if (line.loanLineId() != null) {
                byLoanLine.merge(line.loanLineId(), line.quantity(), Integer::sum);
            }
        }
        if (!byLoanLine.isEmpty()) {
            loans().giveBack(byLoanLine);
        }
        for (FulfillmentDocument document : locked.values()) {
            List<LineFulfillment> reverting = fulfillments(onlyLinesOf(document, byLine));
            if (!reverting.isEmpty()) {
                documents.revert(document.id(), reverting, actorId);
            }
        }
        delivery.cancelDirect(reason, actorId);
        deliveries.saveAndFlush(delivery);
    }

    /** 차입 직납 줄의 대차 품목을 잡는다(받은 수량 +). 매출·발주 문서를 잠근 뒤 부른다. */
    private Map<UUID, UUID> takeLoans(List<DirectDeliveryCommand.Line> lines, Map<UUID, FulfillmentLine> salesLines) {
        List<LoanTake> takes = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            DirectDeliveryCommand.Line line = lines.get(i);
            if (line.loanLineId() != null) {
                takes.add(new LoanTake(
                        "lines[" + i + "].loanLineId",
                        line.loanLineId(),
                        salesLines.get(line.salesLineId()).productId(),
                        line.quantity()));
            }
        }
        return takes.isEmpty() ? Map.of() : loans().take(takes);
    }

    private DirectLoanLines loans() {
        DirectLoanLines loanLines = loans.getIfAvailable();
        if (loanLines == null) {
            throw new IllegalStateException("대차 모듈이 없어 차입 직납을 처리할 수 없습니다");
        }
        return loanLines;
    }

    /** 매출·발주 문서를 문서 id 순서로 잠근다. */
    private Map<UUID, FulfillmentDocument> lock(List<UUID> lineIds) {
        return documents.lockByLines(lineIds.stream().filter(id -> id != null).toList()).stream()
                .collect(Collectors.toMap(
                        FulfillmentDocument::id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    private static Map<UUID, FulfillmentLine> linesOf(FulfillmentDocument document) {
        return document.lines().stream().collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
    }

    private static Map<UUID, Integer> onlyLinesOf(FulfillmentDocument document, Map<UUID, Integer> quantities) {
        Map<UUID, Integer> result = new LinkedHashMap<>();
        document.lines().stream()
                .filter(l -> quantities.containsKey(l.id()))
                .forEach(l -> result.put(l.id(), quantities.get(l.id())));
        return result;
    }

    private static List<LineFulfillment> fulfillments(Map<UUID, Integer> quantities) {
        return quantities.entrySet().stream()
                .map(e -> new LineFulfillment(e.getKey(), e.getValue(), null))
                .toList();
    }

    /** 확정된 매출 문서에만 직납한다(INV-27·28). */
    private static void checkSales(FulfillmentDocument document) {
        if (!"SALES".equals(document.tradeType())) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "매출서에만 직납할 수 있습니다",
                    "INV-27",
                    Map.of("tradeDocumentId", document.id()));
        }
        checkConfirmed(document);
    }

    /**
     * 확정된 매입·선발주 문서의 품목만 직납에 잇는다(INV-26). 그 문서는 매출과 같은 프로젝트이거나 스탁 프로젝트여야 한다. 다른 프로젝트의 발주를 쓰면 그 프로젝트의 잔량과
     * 마진이 어긋난다.
     */
    private void checkPurchase(FulfillmentDocument document, FulfillmentDocument sales) {
        if (!PURCHASE_TYPES.contains(document.tradeType())) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "발주서·선발주 품목만 직납에 연결할 수 있습니다",
                    "INV-26",
                    Map.of("tradeDocumentId", document.id()));
        }
        if (!document.projectId().equals(sales.projectId())
                && !projects.lockState(document.projectId())
                        .map(ProjectLookup.ProjectState::stock)
                        .orElse(false)) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "같은 프로젝트나 스탁 프로젝트의 발주만 직납에 연결할 수 있습니다",
                    "INV-26",
                    Map.of("tradeDocumentId", document.id()));
        }
        checkConfirmed(document);
    }

    private static void checkConfirmed(FulfillmentDocument document) {
        switch (document.status()) {
            case "CONFIRMED" -> {}
            case "DRAFT" ->
                throw new BusinessException(
                        ErrorCode.TRADE_DOCUMENT_STATE_INVALID,
                        "확정된 문서에서만 직납할 수 있습니다",
                        null,
                        Map.of("tradeDocumentId", document.id()));
            default ->
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_CLOSED,
                        "완료·취소된 문서에는 직납할 수 없습니다",
                        "INV-28",
                        Map.of("tradeDocumentId", document.id()));
        }
    }

    /** 잔량 마감된 품목·창고 경유 품목은 직납하지 않는다(INV-27·28). */
    private static void checkLine(FulfillmentLine line, String what) {
        if (line.closed()) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_CLOSED,
                    "잔량 마감된 품목입니다",
                    "INV-28",
                    Map.of("tradeLineId", line.id(), "lineNo", line.lineNo()));
        }
        if (!line.direct()) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "창고 경유 품목은 " + what + "하지 않습니다",
                    "INV-27",
                    Map.of("tradeLineId", line.id(), "lineNo", line.lineNo()));
        }
    }

    private static void checkRemaining(FulfillmentDocument document, FulfillmentLine line, int requested) {
        if (requested > line.remaining()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("tradeDocumentId", document.id());
            details.put("tradeType", document.tradeType());
            details.put("tradeLineId", line.id());
            details.put("lineNo", line.lineNo());
            details.put("remaining", line.remaining());
            details.put("requested", requested);
            throw new BusinessException(ErrorCode.DELIVERY_EXCEEDS_REMAINING, null, "INV-26", details);
        }
    }

    private static BusinessException notLineOf(int index) {
        return BusinessException.invalidField("lines[" + index + "].salesLineId", "NOT_FOUND", "이 문서의 품목이 아닙니다");
    }

    private static BusinessException notCancellable(String reason, String message) {
        return new BusinessException(ErrorCode.REVERSAL_NOT_ALLOWED, message, null, Map.of("reason", reason));
    }
}
