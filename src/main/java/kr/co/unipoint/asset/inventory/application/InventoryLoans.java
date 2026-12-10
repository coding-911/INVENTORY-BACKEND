package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanIssue;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanIssueLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanReceipt;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanReceiptLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.TempInstall;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.TempInstallLine;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.inventory.domain.StockPosting;
import kr.co.unipoint.asset.inventory.domain.StockTransaction;
import kr.co.unipoint.asset.inventory.domain.TransactionType;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.stereotype.Component;

/**
 * 대차 이동: 차입 받기({@link InventoryCommands#loanReceive}), 대여 출고({@link InventoryCommands#loanIssue}), 임시 설치({@link
 * InventoryCommands#tempInstall}). 재고 원장 처리 규칙 13절. 검사 순서와 오류는 인터페이스를 본다. 처리 묶음의 출처는 대차 문서({@code LOAN_DOCUMENT})다.
 */
@Component
class InventoryLoans {

    static final String LOAN_DOCUMENT = "LOAN_DOCUMENT";

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final CorrectionEquipment correctionEquipment;

    InventoryLoans(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            CorrectionEquipment correctionEquipment) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.correctionEquipment = correctionEquipment;
    }

    UUID receive(LoanReceipt receipt, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = receipt.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<LoanReceiptLine> lines = receipt.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(LoanReceiptLine::productId).distinct().toList());
        for (int i = 0; i < lines.size(); i++) {
            LoanReceiptLine line = lines.get(i);
            ProductSnapshot product = product(productById, line.productId(), i);
            if (!product.active()) {
                throw new BusinessException(
                        ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
            }
            checkSerialCount(product, line.serialNos().size(), line.quantity(), i);
        }
        LocationSnapshot location =
                locations.lockForStock(List.of(receipt.locationId())).get(receipt.locationId());
        boolean site = checkReceiveLocation(location, receipt);
        List<StockKey> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            LoanReceiptLine line = lines.get(i);
            StockCondition condition = line.stockCondition();
            if (site ? condition != StockCondition.AVAILABLE : condition == StockCondition.IN_REPAIR) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].stockCondition",
                        "NOT_ALLOWED",
                        site ? "고객사 현장에는 정상 상태로만 받습니다" : "정상·검수 대기·불량 상태로만 받습니다");
            }
            keys.add(new StockKey(
                    line.productId(), location.id(), condition, OwnerType.THIRD_PARTY, receipt.lenderId()));
        }
        ledger.checkCounting(keys, canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(keys.get(i), lines.get(i).quantity());
        }
        ledger.apply(posting, date);

        // 장비 → 원장 줄 → 장비 이력 순서로 저장한다(원장 줄이 장비를, 이력이 원장 줄을 가리킨다)
        StockTransaction transaction = ledger.start(
                TransactionType.LOAN_IN_RECEIPT,
                date,
                requestId,
                receipt.note(),
                t -> t.from(LOAN_DOCUMENT, receipt.loanDocumentId(), receipt.lenderId(), null),
                actorId);
        List<NewEquipment> newEquipment = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            for (String serialNo : lines.get(i).serialNos()) {
                StockKey key = keys.get(i);
                newEquipment.add(new NewEquipment(
                        key.productId(),
                        blankToNull(serialNo),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId(),
                        date));
            }
        }
        List<UUID> equipmentIds =
                newEquipment.isEmpty() ? List.of() : correctionEquipment.create(newEquipment, actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < lines.size(); i++) {
            LoanReceiptLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            if (product.serialManaged()) {
                for (int s = 0; s < line.serialNos().size(); s++) {
                    entries.add(transaction
                            .line(entries.size() + 1, keys.get(i), 1, product, equipmentIds.get(next++), null, null)
                            .forLoanLine(line.loanLineId()));
                }
            } else {
                entries.add(transaction
                        .line(entries.size() + 1, keys.get(i), line.quantity(), product, null, null, null)
                        .forLoanLine(line.loanLineId()));
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        recordArrivals(saved, TransactionType.LOAN_IN_RECEIPT, date, receipt.note(), actorId);
        if (site && !equipmentIds.isEmpty()) {
            equipments.recordTempInstall(equipmentIds, receipt.projectId(), actorId);
        }
        return transaction.id();
    }

    UUID issue(LoanIssue issue, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = issue.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<LoanIssueLine> lines = issue.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(LoanIssueLine::productId).distinct().toList());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            LoanIssueLine line = lines.get(i);
            SerialLines.check(
                    product(productById, line.productId(), i),
                    line.equipmentIds(),
                    line.quantity(),
                    i,
                    "lines[" + i + "].equipmentIds",
                    seen);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                Stream.concat(lines.stream().map(LoanIssueLine::fromLocationId), Stream.of(issue.toLocationId()))
                        .distinct()
                        .toList());
        for (int i = 0; i < lines.size(); i++) {
            checkInternal(locationById.get(lines.get(i).fromLocationId()), "lines[" + i + "].fromLocationId");
        }
        LocationSnapshot to = locationById.get(issue.toLocationId());
        checkExternal(to, "toLocationId", LocationSnapshot.LOAN_OUT, "대여처 위치가 아닙니다");
        if (!issue.borrowerId().equals(to.partnerId())) {
            throw BusinessException.invalidField("toLocationId", "PARTNER_MISMATCH", "빌려 가는 업체의 대여처 위치가 아닙니다");
        }
        List<StockKey> fromKeys = new ArrayList<>();
        List<StockKey> toKeys = new ArrayList<>();
        for (LoanIssueLine line : lines) {
            fromKeys.add(new StockKey(
                    line.productId(), line.fromLocationId(), StockCondition.AVAILABLE, OwnerType.OWN, null));
            toKeys.add(new StockKey(line.productId(), to.id(), StockCondition.AVAILABLE, OwnerType.OWN, null));
        }
        return movePairs(
                TransactionType.LOAN_OUT_ISSUE,
                date,
                requestId,
                issue.note(),
                issue.loanDocumentId(),
                issue.borrowerId(),
                productById,
                fromKeys,
                toKeys,
                lines.stream().map(LoanIssueLine::quantity).toList(),
                lines.stream().map(LoanIssueLine::equipmentIds).toList(),
                lines.stream().map(LoanIssueLine::loanLineId).toList(),
                null,
                canCorrectRecords,
                actorId);
    }

    UUID tempInstall(TempInstall install, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = install.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        List<TempInstallLine> lines = install.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                lines.stream().map(TempInstallLine::productId).distinct().toList());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            TempInstallLine line = lines.get(i);
            SerialLines.check(
                    product(productById, line.productId(), i),
                    line.equipmentIds(),
                    line.quantity(),
                    i,
                    "lines[" + i + "].equipmentIds",
                    seen);
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(
                Stream.concat(lines.stream().map(TempInstallLine::fromLocationId), Stream.of(install.siteLocationId()))
                        .distinct()
                        .toList());
        for (int i = 0; i < lines.size(); i++) {
            checkInternal(locationById.get(lines.get(i).fromLocationId()), "lines[" + i + "].fromLocationId");
        }
        LocationSnapshot site = locationById.get(install.siteLocationId());
        checkExternal(site, "siteLocationId", LocationSnapshot.CUSTOMER_SITE, "고객사 현장 위치가 아닙니다");
        List<StockKey> fromKeys = new ArrayList<>();
        List<StockKey> toKeys = new ArrayList<>();
        for (TempInstallLine line : lines) {
            fromKeys.add(new StockKey(
                    line.productId(),
                    line.fromLocationId(),
                    StockCondition.AVAILABLE,
                    OwnerType.THIRD_PARTY,
                    install.lenderId()));
            toKeys.add(new StockKey(
                    line.productId(), site.id(), StockCondition.AVAILABLE, OwnerType.THIRD_PARTY, install.lenderId()));
        }
        return movePairs(
                TransactionType.TEMP_INSTALL,
                date,
                requestId,
                install.note(),
                install.loanDocumentId(),
                install.lenderId(),
                productById,
                fromKeys,
                toKeys,
                lines.stream().map(TempInstallLine::quantity).toList(),
                lines.stream().map(TempInstallLine::equipmentIds).toList(),
                null,
                install.projectId(),
                canCorrectRecords,
                actorId);
    }

    /**
     * 자사 창고에서 외부 위치로 짝 줄을 쓴다. 실사 잠금 → 현재 재고 → 장비 순서로 본다.
     *
     * @param loanLineIds 줄마다 대차 품목(받은·내보낸 수량을 바꾸는 처리), 아니면 null
     * @param projectId 임시 설치면 장비에 적을 프로젝트, 아니면 null
     */
    private UUID movePairs(
            TransactionType type,
            LocalDate date,
            String requestId,
            String note,
            UUID loanDocumentId,
            UUID counterpartyId,
            Map<UUID, ProductSnapshot> productById,
            List<StockKey> fromKeys,
            List<StockKey> toKeys,
            List<Integer> quantities,
            List<List<UUID>> equipmentIds,
            List<UUID> loanLineIds,
            UUID projectId,
            boolean canCorrectRecords,
            UUID actorId) {
        ledger.checkCounting(Stream.concat(fromKeys.stream(), toKeys.stream()).toList(), canCorrectRecords);
        StockPosting posting = new StockPosting();
        for (int i = 0; i < fromKeys.size(); i++) {
            posting.add(fromKeys.get(i), -quantities.get(i));
            posting.add(toKeys.get(i), quantities.get(i));
        }
        ledger.apply(posting, date);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < fromKeys.size(); i++) {
            StockKey key = fromKeys.get(i);
            for (UUID equipmentId : equipmentIds.get(i)) {
                expected.add(new EquipmentAt(
                        equipmentId,
                        key.productId(),
                        key.locationId(),
                        key.condition(),
                        key.ownerType(),
                        key.ownerPartnerId()));
            }
        }
        if (!expected.isEmpty()) {
            equipments.lockAt(expected, date);
        }

        StockTransaction transaction = ledger.start(
                type, date, requestId, note, t -> t.from(LOAN_DOCUMENT, loanDocumentId, counterpartyId, null), actorId);
        List<LedgerEntry> entries = new ArrayList<>();
        for (int i = 0; i < fromKeys.size(); i++) {
            ProductSnapshot product = productById.get(fromKeys.get(i).productId());
            UUID loanLineId = loanLineIds == null ? null : loanLineIds.get(i);
            if (product.serialManaged()) {
                for (UUID equipmentId : equipmentIds.get(i)) {
                    addPair(transaction, entries, fromKeys.get(i), toKeys.get(i), 1, product, equipmentId, loanLineId);
                }
            } else {
                addPair(
                        transaction,
                        entries,
                        fromKeys.get(i),
                        toKeys.get(i),
                        quantities.get(i),
                        product,
                        null,
                        loanLineId);
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        recordArrivals(saved, type, date, note, actorId);
        List<UUID> moved = equipmentIds.stream().flatMap(List::stream).toList();
        if (projectId != null && !moved.isEmpty()) {
            equipments.recordTempInstall(moved, projectId, actorId);
        }
        return transaction.id();
    }

    /**
     * 받을 위치: 자사 창고, 또는 고객사 현장(③ 원물 반환 방식만, 프로젝트 필수).
     *
     * @return 고객사 현장이면 true
     */
    private static boolean checkReceiveLocation(LocationSnapshot location, LoanReceipt receipt) {
        if (location == null) {
            throw BusinessException.invalidField("locationId", "NOT_FOUND", "없는 위치입니다");
        }
        boolean site = LocationSnapshot.CUSTOMER_SITE.equals(location.locationType());
        if (!location.internal() && !site) {
            throw BusinessException.invalidField("locationId", "NOT_ALLOWED", "자사 창고나 고객사 현장 위치로만 받습니다");
        }
        if (!location.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
        }
        if (site) {
            if (!receipt.toSiteAllowed()) {
                throw new BusinessException(
                        ErrorCode.LOAN_NO_PERMANENT_DELIVERY,
                        "고객사 현장으로 바로 받는 것은 원물 반환(③) 방식 차입만 됩니다. ①② 방식은 차입 직납으로 기록합니다",
                        "INV-40",
                        Map.of("locationId", location.id()));
            }
            if (receipt.projectId() == null) {
                throw BusinessException.invalidField("projectId", "REQUIRED", "고객사 현장으로 받으면 프로젝트를 골라 주세요");
            }
        }
        return site;
    }

    private static void checkInternal(LocationSnapshot location, String field) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!location.internal()) {
            throw BusinessException.invalidField(field, "NOT_INTERNAL", "자사 창고 위치가 아닙니다");
        }
    }

    private static void checkExternal(LocationSnapshot location, String field, String type, String message) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
        if (!type.equals(location.locationType())) {
            throw BusinessException.invalidField(field, "NOT_ALLOWED", message);
        }
        if (!location.active()) {
            throw new BusinessException(ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", location.id()));
        }
    }

    /** 들어온 줄(+)의 장비를 그 자리로 옮기고 이력을 남긴다. 새로 만든 장비는 자리 그대로 이력만 남는다. */
    private void recordArrivals(
            List<LedgerEntry> saved, TransactionType type, LocalDate date, String note, UUID actorId) {
        List<LedgerEvent> events = saved.stream()
                .filter(entry -> entry.equipmentId() != null && entry.quantityDelta() > 0)
                .map(entry -> new LedgerEvent(
                        entry.equipmentId(),
                        type.name(),
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        note))
                .toList();
        if (!events.isEmpty()) {
            equipments.recordLedger(events, actorId);
        }
    }

    /** 나가는 줄과 들어오는 줄을 같은 pairId로 넣는다. 대차 품목은 두 줄에 모두 적는다. */
    private static void addPair(
            StockTransaction transaction,
            List<LedgerEntry> entries,
            StockKey from,
            StockKey to,
            int quantity,
            ProductSnapshot product,
            UUID equipmentId,
            UUID loanLineId) {
        UUID pairId = UUID.randomUUID();
        entries.add(transaction
                .line(entries.size() + 1, from, -quantity, product, equipmentId, pairId, null)
                .forLoanLine(loanLineId));
        entries.add(transaction
                .line(entries.size() + 1, to, quantity, product, equipmentId, pairId, null)
                .forLoanLine(loanLineId));
    }

    private static ProductSnapshot product(Map<UUID, ProductSnapshot> productById, UUID productId, int index) {
        ProductSnapshot product = productById.get(productId);
        if (product == null) {
            throw BusinessException.invalidField("lines[" + index + "].productId", "NOT_FOUND", "없는 제품입니다");
        }
        return product;
    }

    /** 시리얼 제품은 수량만큼 시리얼(미확인 포함)을 넣는다(INV-23). 시리얼 제품이 아니면 시리얼을 넣지 않는다. */
    private static void checkSerialCount(ProductSnapshot product, int serials, int quantity, int index) {
        if (product.serialManaged() ? serials != quantity : serials != 0) {
            if (!product.serialManaged()) {
                throw BusinessException.invalidField(
                        "lines[" + index + "].serials", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("line", index);
            details.put("quantity", quantity);
            details.put("serialCount", serials);
            throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
