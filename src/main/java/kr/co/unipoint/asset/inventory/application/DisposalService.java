package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EndEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.DraftLine;
import kr.co.unipoint.asset.inventory.domain.DraftLines;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.StockTransactionRepository;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 폐기 요청과 승인 (API 목록 "폐기 요청", 재고 원장 처리 규칙 5.6, INV-77). 요청하면 유형 DISPOSAL 묶음을 승인 대기(DRAFT)로 만들고 요청 줄만 둔다(재고는
 * 그대로). {@code APPROVE} 권한자가 승인하면 그날 날짜로 다시 검사해 원장에 반영하고(3단계 확정 결정 ⑧), 반려하면 묶음을 반려로 남긴다.
 *
 * <p>자사 창고 위치의 자사 소유 불량 재고만 폐기한다. 타사 소유 물건은 우리가 없앨 수 없고, 정상·검수 대기 재고는 먼저 불량으로 판정한다.
 */
@Service
public class DisposalService {

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final StockTransactionRepository transactions;
    private final DraftLines draftLines;
    private final ReviewRequests reviews;

    DisposalService(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            StockTransactionRepository transactions,
            DraftLines draftLines,
            ReviewRequests reviews) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.transactions = transactions;
        this.draftLines = draftLines;
        this.reviews = reviews;
    }

    /** @param reviewRequestId 같이 만든 승인 요청 */
    public record Result(UUID transactionId, UUID reviewRequestId) {}

    /**
     * 검사 순서: 제품(없음 400) → 시리얼 장비 수({@code SERIAL_COUNT_MISMATCH}) → 위치(없음·자사 창고 아님 400) → 승인자(비었거나 APPROVE 권한자가
     * 아니면 400) → 승인 대기 폐기 요청에 든 장비(400 {@code lines[i].equipmentIds DISPOSAL_PENDING}) → 지금 불량 재고에서 승인 대기 폐기 요청 수량을
     * 뺀 것({@code STOCK_INSUFFICIENT}) → 장비(그 위치의 불량이 아니면 {@code EQUIPMENT_STATE_INVALID}). 업무 날짜는 받지 않는다(승인한 날로
     * 기록한다). 승인 대기 요청은 재고를 잡아 두지 않으므로(다른 처리는 막지 않는다) 같은 재고를 두 번 요청하는 것만 여기서 막는다.
     */
    @Transactional
    public Result request(DisposalCommand command, String requestId, UUID actorId) {
        LocalDate today = ledger.today();
        List<DisposalCommand.Line> lines = command.lines();
        List<StockKey> keys = new ArrayList<>();
        for (DisposalCommand.Line line : lines) {
            keys.add(new StockKey(line.productId(), line.locationId(), StockCondition.DEFECTIVE, OwnerType.OWN, null));
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(DisposalCommand.Line::productId).distinct().toList());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            DisposalCommand.Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            SerialLines.check(product, line.equipmentIds(), line.quantity(), i, "lines[" + i + "].equipmentIds", seen);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(DisposalCommand.Line::locationId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            LocationSnapshot location = locationById.get(lines.get(i).locationId());
            String field = "lines[" + i + "].locationId";
            if (location == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
            }
            if (!location.internal()) {
                throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치의 재고만 폐기할 수 있습니다");
            }
        }
        reviews.checkReviewer(command.reviewerId());
        List<DraftLine> pending = draftLines.pending(TransactionType.DISPOSAL, productById.keySet());
        Set<UUID> pendingEquipment = new HashSet<>();
        for (DraftLine line : pending) {
            if (line.equipmentId() != null) {
                pendingEquipment.add(line.equipmentId());
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                if (pendingEquipment.contains(equipmentId)) {
                    throw BusinessException.invalidField(
                            "lines[" + i + "].equipmentIds", "DISPOSAL_PENDING", "이미 폐기 승인을 기다리는 장비입니다");
                }
            }
        }
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), -lines.get(i).quantity());
        }
        Set<StockKey> requestedKeys = new HashSet<>(keys);
        for (DraftLine line : pending) {
            if (requestedKeys.contains(line.key())) {
                posting.add(line.key(), line.delta());
            }
        }
        ledger.checkAvailable(posting);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
                expected.add(at(equipmentId, keys.get(i)));
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, today);
        }

        StockTransaction transaction = ledger.startDraft(
                TransactionType.DISPOSAL,
                today,
                requestId,
                command.note(),
                t -> t.because(null, command.reason()),
                actorId);
        List<DraftLine> requested = new ArrayList<>();
        int units = 0;
        for (int i = 0; i < lines.size(); i++) {
            DisposalCommand.Line line = lines.get(i);
            units += line.quantity();
            if (productById.get(line.productId()).serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    requested.add(new DraftLine(requested.size() + 1, keys.get(i), -1, equipmentId));
                }
            } else {
                requested.add(new DraftLine(requested.size() + 1, keys.get(i), -line.quantity(), null));
            }
        }
        draftLines.save(transaction.id(), requested);
        UUID reviewRequestId = reviews.requestApproval(
                ReviewRequests.DISPOSAL,
                ReviewRequests.TARGET_STOCK_TRANSACTION,
                transaction.id(),
                "폐기 · " + transaction.transactionNo() + " · " + units + "개 · "
                        + command.reason().strip(),
                command.reviewerId(),
                null,
                actorId);
        return new Result(transaction.id(), reviewRequestId);
    }

    /**
     * 폐기 승인·반려·거둠(대기함에서, 같은 트랜잭션). 승인하면 그날 날짜로 업무 날짜(마감된 달) → 실사 잠금 → 불량 재고 → 장비를 다시 검사하고(API 명세서 1.10) 묶음을
     * 확정해 원장 줄을 쓰고 장비를 폐기로 끝낸다. 막히면 승인도 저장되지 않는다. 반려하면 원장 없이 반려로, 요청자가 거두면 거둠으로 남긴다(묶었던 장비는 풀린다).
     */
    @EventListener
    public void onReviewDecided(ReviewDecided decided) {
        if (!ReviewRequests.DISPOSAL.equals(decided.requestType())) {
            return;
        }
        StockTransaction transaction = transactions
                .findForUpdate(decided.targetId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!decided.approved()) {
            if (decided.withdrawn()) {
                transaction.withdraw();
            } else {
                transaction.reject();
            }
            transactions.saveAndFlush(transaction);
            return;
        }
        LocalDate today = ledger.today();
        ledger.checkDate(today, false);
        List<DraftLine> lines = draftLines.find(transaction.id());
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(l -> l.key().productId()).distinct().toList());
        locations.lockForStock(
                lines.stream().map(l -> l.key().locationId()).distinct().toList());
        List<StockKey> keys = lines.stream().map(DraftLine::key).toList();
        ledger.checkCounting(keys, false);
        StockPosting posting = new StockPosting();
        for (DraftLine line : lines) {
            posting.add(line.key(), line.delta());
        }
        ledger.apply(posting, today);
        List<EquipmentAt> expected = lines.stream()
                .filter(l -> l.equipmentId() != null)
                .map(l -> at(l.equipmentId(), l.key()))
                .toList();
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, today);
        }

        transaction.approve(today, decided.actorId());
        transactions.saveAndFlush(transaction);
        List<LedgerEntry> entries = new ArrayList<>();
        for (DraftLine line : lines) {
            entries.add(transaction.line(
                    line.lineNo(),
                    line.key(),
                    line.delta(),
                    productById.get(line.key().productId()),
                    line.equipmentId(),
                    null,
                    null));
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<EndEvent> events = saved.stream()
                .filter(e -> e.equipmentId() != null)
                .map(e -> new EndEvent(
                        e.equipmentId(), TransactionType.DISPOSAL.name(), today, e.id(), transaction.reason()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordDisposal(events, decided.actorId());
        }
    }

    private static EquipmentAt at(UUID equipmentId, StockKey key) {
        return new EquipmentAt(
                equipmentId, key.productId(), key.locationId(), key.condition(), key.ownerType(), key.ownerPartnerId());
    }
}
