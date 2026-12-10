package kr.co.unipoint.asset.delivery.application;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.api.SiteDeliveries;
import kr.co.unipoint.asset.delivery.domain.Delivery;
import kr.co.unipoint.asset.delivery.domain.DeliveryRepository;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Corrected;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.Issue;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.IssueLine;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.product.api.BundleSnapshot;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.project.api.TradeFulfillments;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentDocument;
import kr.co.unipoint.asset.project.api.TradeFulfillments.FulfillmentLine;
import kr.co.unipoint.asset.project.api.TradeFulfillments.LineFulfillment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 창고 출고 (API 목록 "창고 출고", INV-03). delivery가 매출 문서와 잔량을 보고 inventory가 ISSUE 처리를 만든 뒤, 같은 트랜잭션에서 납품 회차(창고 경유,
 * 확정)와 납품 품목(시리얼은 장비마다 한 줄)을 만든다. 모든 품목의 잔량이 0이 되면 문서가 완료된다.
 *
 * <p>배정 소진과 다른 프로젝트 배정 검사({@code ALLOCATED_TO_OTHER_PROJECT}, INV-35·36)는 inventory 출고 안에서 한다({@link
 * InventoryCommands#issue}). 원물 반환 차입 장비 검사({@code LOAN_NO_PERMANENT_DELIVERY}, INV-40)는 대차 기능에서 더한다.
 */
@Service
public class IssueService implements SiteDeliveries {

    static final String DELIVERY_NUMBER = "DL-%s-%06d";

    private final TradeFulfillments documents;
    private final InventoryCommands inventory;
    private final DeliveryRepository deliveries;
    private final ProductLookup products;

    IssueService(
            TradeFulfillments documents,
            InventoryCommands inventory,
            DeliveryRepository deliveries,
            ProductLookup products) {
        this.documents = documents;
        this.inventory = inventory;
        this.deliveries = deliveries;
        this.products = products;
    }

    /**
     * 검사 순서: 문서(없음 400, 매출이 아님 {@code TRADE_LINE_MISMATCH}, 작성 중 {@code TRADE_DOCUMENT_STATE_INVALID}, 완료·취소 {@code
     * TRADE_LINE_CLOSED}) → 품목(문서에 없음 400, 마감 {@code TRADE_LINE_CLOSED}, 직납 {@code TRADE_LINE_MISMATCH}) → 잔량({@code
     * DELIVERY_EXCEEDS_REMAINING}) → 구성 묶음 납품이면 묶음({@link #bundleComponents}, {@link #checkBundle}) → 재고 처리(업무 날짜·제품·장비 수·위치·실사 잠금·재고·장비, {@link InventoryCommands#issue}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 7일보다 지난 날짜와 실사 중 범위도 된다
     * @return 만든 납품 회차 id
     */
    @Transactional
    public UUID issue(IssueCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        return issue(command, requestId, canCorrectRecords, actorId, Map.of(), null, false)
                .id();
    }

    @Override
    public UUID deliverInstalled(SiteDelivery delivery, String requestId, boolean canCorrectRecords, UUID actorId) {
        IssueCommand command = new IssueCommand(
                delivery.businessDate(),
                delivery.tradeDocumentId(),
                delivery.place(),
                null,
                delivery.note(),
                null,
                delivery.lines().stream()
                        .map(line -> new IssueCommand.Line(
                                line.tradeLineId(),
                                line.locationId(),
                                OwnerType.THIRD_PARTY,
                                delivery.ownerPartnerId(),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList());
        return issue(command, requestId, canCorrectRecords, actorId, Map.of(), null, true)
                .id();
    }

    /**
     * 창고 출고 정정 (API 목록 "창고 출고 정정"). 원래 출고를 묶음 전체 취소하고(납품 회차 취소) 같은 트랜잭션에서 {@code command}로 다시 출고한다(새 납품
     * 회차, {@link InventoryCommands#correct}). 같은 문서면 잔량 마감된 품목과 완료된 문서에도 취소로 되돌린 수량까지 다시 낼 수 있다.
     *
     * <p>원래 회차와 같은 구성 묶음으로 다시 내면 묶음은 원래 회차에 남긴 구성으로 검사한다. 그 뒤 묶음 구성이 바뀌었거나 사용 중지돼도 정정할 수 있다.
     *
     * <p>검사 순서: 원래 출고(없음·출고 아님 404) → 처리 취소의 검사 → 창고 출고의 검사({@link #issue}).
     *
     * @return 취소 묶음 id와 새 납품 회차 id
     */
    @Transactional
    public CorrectedIssue correct(
            UUID transactionId,
            String reason,
            IssueCommand command,
            String requestId,
            boolean canCorrectRecords,
            UUID actorId) {
        Delivery[] delivery = new Delivery[1];
        Corrected corrected = inventory.correct(
                transactionId, "ISSUE", reason, requestId, canCorrectRecords, false, actorId, correction -> {
                    delivery[0] = issue(
                            command,
                            requestId,
                            canCorrectRecords,
                            actorId,
                            ReceiptService.sameDocument(correction, command.tradeDocumentId()),
                            deliveries.findByTransactionId(transactionId).orElse(null),
                            false);
                    return delivery[0].transactionId();
                });
        return new CorrectedIssue(corrected.reversalId(), delivery[0].id());
    }

    /** @param deliveryId 다시 출고한 납품 회차 */
    public record CorrectedIssue(UUID reversalId, UUID deliveryId) {}

    /**
     * @param correcting 정정이면 거래 품목마다 취소로 되돌린 수량. 그만큼은 마감된 품목·완료 문서에도 낸다
     * @param original 정정이면 원래 납품 회차. 아니면 null
     * @param site 임시 설치 납품 전환이면 true(고객사 현장에서 낸다)
     */
    private Delivery issue(
            IssueCommand command,
            String requestId,
            boolean canCorrectRecords,
            UUID actorId,
            Map<UUID, Integer> correcting,
            Delivery original,
            boolean site) {
        FulfillmentDocument document = documents
                .lock(command.tradeDocumentId())
                .orElseThrow(() -> BusinessException.invalidField("tradeDocumentId", "NOT_FOUND", "없는 문서입니다"));
        checkDocument(document, !correcting.isEmpty());
        Map<UUID, FulfillmentLine> lineById =
                document.lines().stream().collect(Collectors.toMap(FulfillmentLine::id, Function.identity()));
        List<IssueCommand.Line> lines = command.lines();
        Map<UUID, Integer> requested = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            IssueCommand.Line line = lines.get(i);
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
                        "직납 품목은 창고에서 출고하지 않습니다",
                        "INV-27",
                        Map.of("tradeLineId", tradeLine.id(), "lineNo", tradeLine.lineNo()));
            }
            requested.merge(tradeLine.id(), line.quantity(), Integer::sum);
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
                throw new BusinessException(ErrorCode.DELIVERY_EXCEEDS_REMAINING, null, null, details);
            }
        }

        Map<UUID, Integer> components = command.bundle() == null ? null : bundleComponents(command.bundle(), original);
        Boolean shortage = components == null ? null : checkBundle(command.bundle(), components, lines, lineById);

        Issue issue = new Issue(
                command.businessDate(),
                ReceiptService.SOURCE_TRADE_DOCUMENT,
                document.id(),
                document.partnerId(),
                document.projectId(),
                command.referenceNo(),
                command.note(),
                lines.stream()
                        .map(line -> new IssueLine(
                                line.tradeLineId(),
                                lineById.get(line.tradeLineId()).productId(),
                                line.locationId(),
                                line.ownerType(),
                                line.ownerPartnerId(),
                                line.quantity(),
                                line.equipmentIds()))
                        .toList());
        UUID transactionId = site
                ? inventory.issueFromSite(issue, requestId, canCorrectRecords, actorId)
                : inventory.issue(issue, requestId, canCorrectRecords, actorId);
        documents.record(
                document.id(),
                requested.entrySet().stream()
                        .map(e -> new LineFulfillment(e.getKey(), e.getValue(), null))
                        .toList(),
                transactionId,
                actorId);

        String number = DELIVERY_NUMBER.formatted(
                command.businessDate().format(DateTimeFormatter.BASIC_ISO_DATE), deliveries.nextNumber());
        Delivery delivery = Delivery.warehouseIssue(
                number,
                document.projectId(),
                document.id(),
                document.partnerId(),
                command.businessDate(),
                command.place(),
                transactionId,
                command.note(),
                actorId);
        if (shortage != null) {
            delivery.bundle(command.bundle().bundleId(), command.bundle().setQuantity(), components, shortage);
        }
        for (IssueCommand.Line line : lines) {
            UUID productId = lineById.get(line.tradeLineId()).productId();
            if (line.equipmentIds().isEmpty()) {
                delivery.addLine(productId, line.quantity(), line.tradeLineId(), null);
            } else {
                for (UUID equipmentId : line.equipmentIds()) {
                    delivery.addLine(productId, 1, line.tradeLineId(), equipmentId);
                }
            }
        }
        return deliveries.saveAndFlush(delivery);
    }

    /**
     * 검사할 묶음 구성(#90). 정정에서 원래 회차와 같은 묶음이면 원래 회차에 남긴 구성이다. 아니면 묶음 행을 공유 잠금해 처리하는 동안 구성이 바뀌거나 묶음이
     * 지워지지 않게 하고 지금 구성을 쓴다: 없거나 삭제됨·사용 중지·구성품 없음 400 {@code VALIDATION_FAILED}.
     *
     * @return 구성품 id → 세트당 수량
     */
    private Map<UUID, Integer> bundleComponents(IssueCommand.Bundle bundle, Delivery original) {
        if (original != null && bundle.bundleId().equals(original.bundleId())) {
            return original.bundleComponents();
        }
        BundleSnapshot snapshot = products.lockBundle(bundle.bundleId())
                .orElseThrow(() -> BusinessException.invalidField("bundle.bundleId", "NOT_FOUND", "없는 묶음입니다"));
        if (!snapshot.active()) {
            throw BusinessException.invalidField("bundle.bundleId", "INACTIVE", "사용 중지된 묶음입니다");
        }
        if (snapshot.components().isEmpty()) {
            throw BusinessException.invalidField("bundle.bundleId", "NO_COMPONENTS", "구성품이 없는 묶음입니다");
        }
        return snapshot.components();
    }

    /**
     * 구성 묶음 납품 검사(#90). 검사 순서: 품목마다 묶음의 구성품인지 → 구성품마다 세트당 수량 × 세트 수 이하인지(더 많으면 400 {@code
     * VALIDATION_FAILED}). 덜 보낸 수량은 매출 잔량으로 남는다.
     *
     * @param components 구성품 id → 세트당 수량({@link #bundleComponents})
     * @return 구성품을 하나라도 세트당 수량 × 세트 수보다 적게 보냈는지(빠진 구성품 포함)
     */
    private static boolean checkBundle(
            IssueCommand.Bundle bundle,
            Map<UUID, Integer> components,
            List<IssueCommand.Line> lines,
            Map<UUID, FulfillmentLine> lineById) {
        Map<UUID, Integer> sent = new LinkedHashMap<>();
        Map<UUID, Integer> firstLine = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            UUID productId = lineById.get(lines.get(i).tradeLineId()).productId();
            if (!components.containsKey(productId)) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].tradeLineId", "NOT_IN_BUNDLE", "이 묶음의 구성품이 아닙니다");
            }
            sent.merge(productId, lines.get(i).quantity(), Integer::sum);
            firstLine.putIfAbsent(productId, i);
        }
        boolean shortage = false;
        for (Map.Entry<UUID, Integer> component : components.entrySet()) {
            int expected = component.getValue() * bundle.setQuantity();
            int quantity = sent.getOrDefault(component.getKey(), 0);
            if (quantity > expected) {
                throw BusinessException.invalidField(
                        "lines[" + firstLine.get(component.getKey()) + "].quantity",
                        "EXCEEDS_SET",
                        "세트당 수량 × 세트 수(" + expected + ")보다 많이 보낼 수 없습니다");
            }
            shortage |= quantity < expected;
        }
        return shortage;
    }

    /** 확정된 매출 문서에서만 출고한다(INV-27·28). */
    private static void checkDocument(FulfillmentDocument document, boolean correcting) {
        if (!"SALES".equals(document.tradeType())) {
            throw new BusinessException(
                    ErrorCode.TRADE_LINE_MISMATCH,
                    "매출 문서에서만 출고할 수 있습니다",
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
                throw new BusinessException(ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "확정된 문서에서만 출고할 수 있습니다", null, null);
            default -> throw closedDocument(document);
        }
    }

    private static BusinessException closedDocument(FulfillmentDocument document) {
        return new BusinessException(
                ErrorCode.TRADE_LINE_CLOSED,
                "완료·취소된 문서에서는 출고할 수 없습니다",
                "INV-28",
                Map.of("tradeDocumentId", document.id(), "status", document.status()));
    }
}
