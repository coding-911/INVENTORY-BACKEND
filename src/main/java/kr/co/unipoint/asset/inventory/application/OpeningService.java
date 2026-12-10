package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.LoanStock;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.OpeningCommand.Line;
import kr.co.unipoint.asset.inventory.application.OpeningCommand.Serial;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 초기 재고 넣기 (API 목록 "초기 재고 넣기", 확정 사항 #53, INV-58·60·70). 유형 OPENING. 기준일 날짜로만, 첫 월 마감 전까지만 넣는다. 시리얼 제품은 수량만큼
 * 장비를 만들고 원장 줄은 장비마다 +1이다.
 *
 * <p>타사 소유·대여처·고객사 현장 재고는 기준일 전 대차의 품목에 연결해 넣는다(INV-60, #56). 한 번에 대차 문서 하나의 재고만 넣고 처리 묶음의 출처에 그
 * 대차 문서를 남긴다(#86). 대차 쪽 검사와 받은·내보낸 수량 올리기는 {@link LoanStock#linkOpening}(loan 구현)이 한다.
 */
@Service
public class OpeningService {

    private final StockLedger ledger;
    private final InventoryRecords records;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final CorrectionEquipment correctionEquipment;
    private final ObjectProvider<LoanStock> loans;

    OpeningService(
            StockLedger ledger,
            InventoryRecords records,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            CorrectionEquipment correctionEquipment,
            ObjectProvider<LoanStock> loans) {
        this.ledger = ledger;
        this.records = records;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.correctionEquipment = correctionEquipment;
        this.loans = loans;
    }

    /**
     * 검사 순서: 업무 날짜(미래·마감, 7일 제한 없음) → 기준일(안 정함·다른 날짜·마감 뒤 {@code OPENING_NOT_ALLOWED}) → 제품(없음 400, 사용 중지
     * {@code PRODUCT_INACTIVE}) → 위치(없음 400, 사용 중지 {@code LOCATION_INACTIVE}, 위치와 상태가 맞지 않음 400) → 시리얼 수({@code
     * SERIAL_COUNT_MISMATCH}) → 대차(대차 품목 없는 타사·대여처·고객사 현장 재고 {@code OPENING_NOT_ALLOWED}, 대차 문서가 둘 이상 400, 대차 쪽 오류는
     * {@link LoanStock#linkOpening}) → 실사 잠금 → 현재 재고 → 시리얼 겹침({@code SERIAL_DUPLICATE}).
     *
     * @param requestId 중복 요청 키
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 실사 중 범위에도 넣을 수 있다
     * @return 만든 처리 묶음 id
     */
    @Transactional
    public UUID open(OpeningCommand command, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = command.businessDate();
        ledger.checkDate(date, true);
        checkCutover(date);
        List<Line> lines = command.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(Line::productId).distinct().toList());
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                lines.stream().map(Line::locationId).distinct().toList());
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            checkProduct(productById.get(line.productId()), i);
            checkLocation(locationById.get(line.locationId()), line.stockCondition(), i);
            checkSerials(productById.get(line.productId()), line, i);
            keys.add(StockKey.of(
                    line.productId(),
                    line.locationId(),
                    line.stockCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    "lines[" + i + "].ownerPartnerId"));
        }
        UUID loanDocumentId = linkLoans(lines, locationById);
        ledger.checkCounting(keys, canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);

        // 장비 → 원장 줄 → 장비 이력 순서로 저장한다(원장 줄이 장비를, 이력이 원장 줄을 가리킨다)
        StockTransaction transaction = loanDocumentId == null
                ? ledger.start(TransactionType.OPENING, date, requestId, command.note(), actorId)
                : ledger.start(
                        TransactionType.OPENING,
                        date,
                        requestId,
                        command.note(),
                        t -> t.from(InventoryLoans.LOAN_DOCUMENT, loanDocumentId, null, null),
                        actorId);
        List<NewEquipment> newEquipment = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            for (Serial serial : line.serials()) {
                newEquipment.add(new NewEquipment(
                        line.productId(),
                        blankToNull(serial.serialNo()),
                        line.locationId(),
                        line.stockCondition(),
                        line.ownerType(),
                        line.ownerPartnerId(),
                        date));
            }
        }
        List<UUID> equipmentIds =
                newEquipment.isEmpty() ? List.of() : correctionEquipment.create(newEquipment, actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (Serial serial : line.serials()) {
                    entries.add(transaction
                            .line(
                                    entries.size() + 1,
                                    keys.get(i),
                                    1,
                                    product,
                                    equipmentIds.get(next++),
                                    null,
                                    serial.note())
                            .forLoanLine(line.loanLineId()));
                }
            } else {
                entries.add(transaction
                        .line(entries.size() + 1, keys.get(i), line.quantity(), product, null, null, null)
                        .forLoanLine(line.loanLineId()));
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        TransactionType.OPENING.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        entry.note()))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
        return transaction.id();
    }

    /**
     * 대차가 걸린 재고(타사 소유, 대여처·고객사 현장)는 대차 품목에 연결해야 한다(INV-60). 연결한 줄은 loan이 대차 문서를 잠그고 확인한 뒤 받은·내보낸 수량을
     * 올린다. 한 번에 대차 문서 하나만(#86).
     *
     * @return 연결한 대차 문서. 없으면 null
     */
    private UUID linkLoans(List<Line> lines, Map<UUID, LocationSnapshot> locationById) {
        List<LoanStock.OpeningLink> links = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            LocationSnapshot location = locationById.get(line.locationId());
            if (line.loanLineId() == null) {
                if (line.ownerType() == OwnerType.THIRD_PARTY || !location.internal() && !isRepair(location)) {
                    throw notAllowed("타사 소유·대여처·고객사 현장 재고는 대차 품목에 연결해 넣습니다", "INV-60");
                }
                continue;
            }
            links.add(new LoanStock.OpeningLink(
                    "lines[" + i + "].loanLineId",
                    line.loanLineId(),
                    line.productId(),
                    location.locationType(),
                    location.partnerId(),
                    line.stockCondition(),
                    line.ownerType(),
                    line.ownerPartnerId(),
                    line.quantity()));
        }
        if (links.isEmpty()) {
            return null;
        }
        if (links.size() < lines.size()) {
            throw oneLoanDocument(links.getFirst().field());
        }
        LoanStock loanStock = loans.getIfAvailable();
        if (loanStock == null) {
            throw notAllowed("대차 기능이 없어 대차가 걸린 재고를 넣을 수 없습니다", "INV-60");
        }
        Set<UUID> documents = new HashSet<>(loanStock.linkOpening(links).values());
        if (documents.size() > 1) {
            throw oneLoanDocument(links.getFirst().field());
        }
        return documents.iterator().next();
    }

    private static BusinessException oneLoanDocument(String field) {
        return BusinessException.invalidField(field, "ONE_LOAN_DOCUMENT", "대차가 걸린 초기 재고는 대차 문서 하나씩 따로 넣습니다");
    }

    /** 기준일을 공유 잠금하고 본다. 마감된 달이 있으면 첫 마감 뒤다. */
    private void checkCutover(LocalDate date) {
        LocalDate cutover = records.lockCutoverDate().orElseThrow(() -> notAllowed("기준일을 먼저 정해 주세요", "INV-58"));
        if (!cutover.equals(date)) {
            throw notAllowed("초기 재고는 기준일(" + cutover + ") 날짜로만 넣을 수 있습니다", "INV-58");
        }
        if (records.anyClosed()) {
            throw notAllowed("첫 월 마감 뒤에는 초기 재고를 넣을 수 없습니다", "INV-58");
        }
    }

    private static void checkProduct(ProductSnapshot product, int index) {
        if (product == null) {
            throw BusinessException.invalidField("lines[" + index + "].productId", "NOT_FOUND", "없는 제품입니다");
        }
        if (!product.active()) {
            throw new BusinessException(ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
        }
    }

    /** 자사 창고 위치는 수리 중이 아닌 상태, 수리처 위치는 수리 중 상태만, 대여처·고객사 현장은 정상 상태만. */
    private static void checkLocation(LocationSnapshot location, StockCondition condition, int index) {
        String field = "lines[" + index + "].locationId";
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
        }
        boolean repair = isRepair(location);
        if (!location.internal() && !repair) {
            if (condition != StockCondition.AVAILABLE) {
                throw BusinessException.invalidField(
                        "lines[" + index + "].stockCondition", "LOCATION_CONDITION", "대여처·고객사 현장 재고는 정상 상태로 넣습니다");
            }
            return;
        }
        if (repair != (condition == StockCondition.IN_REPAIR)) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].stockCondition",
                    "LOCATION_CONDITION",
                    "수리처 위치는 수리 중 상태로, 자사 창고 위치는 수리 중이 아닌 상태로 넣습니다");
        }
    }

    /** 시리얼 제품은 수량만큼 시리얼(미확인 포함)을 넣는다(INV-23). 시리얼 제품이 아니면 시리얼을 넣지 않는다. */
    private static void checkSerials(ProductSnapshot product, Line line, int index) {
        if (product.serialManaged()) {
            if (line.serials().size() != line.quantity()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("line", index);
                details.put("quantity", line.quantity());
                details.put("serialCount", line.serials().size());
                throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
            }
        } else if (!line.serials().isEmpty()) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].serials", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
        }
    }

    private static boolean isRepair(LocationSnapshot location) {
        return LocationSnapshot.REPAIR.equals(location.locationType());
    }

    private static BusinessException notAllowed(String message, String invariant) {
        return new BusinessException(ErrorCode.OPENING_NOT_ALLOWED, message, invariant, null);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
