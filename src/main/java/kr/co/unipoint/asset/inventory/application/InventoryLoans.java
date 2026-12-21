package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanIssue;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanIssueLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanReceipt;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanReceiptLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanSettlement;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanSettlementLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.SettlementKind;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.TempInstall;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.TempInstallLine;
import kr.co.unipoint.asset.inventory.api.OwnedProduct;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EndEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.EquipmentAt;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.LedgerEvent;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.NewEquipment;
import kr.co.unipoint.asset.inventory.api.StockAllocations;
import kr.co.unipoint.asset.inventory.api.StockAllocations.IssuedStock;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 대차 이동: 차입 받기({@link InventoryCommands#loanReceive}), 대여 출고({@link InventoryCommands#loanIssue}), 임시 설치({@link
 * InventoryCommands#tempInstall}), 대차 정산({@link InventoryCommands#loanSettle}). 재고 원장 처리 규칙 13절. 검사 순서와 오류는 인터페이스를 본다. 처리 묶음의 출처는 대차 문서({@code LOAN_DOCUMENT})다.
 */
@Component
class InventoryLoans {

    static final String LOAN_DOCUMENT = "LOAN_DOCUMENT";

    private final StockLedger ledger;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final CorrectionEquipment correctionEquipment;
    private final ObjectProvider<StockAllocations> allocations;

    InventoryLoans(
            StockLedger ledger,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            CorrectionEquipment correctionEquipment,
            ObjectProvider<StockAllocations> allocations) {
        this.ledger = ledger;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.correctionEquipment = correctionEquipment;
        this.allocations = allocations;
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

    UUID settle(LoanSettlement settlement, String requestId, boolean canCorrectRecords, UUID actorId) {
        LocalDate date = settlement.businessDate();
        ledger.checkDate(date, canCorrectRecords);
        SettlementKind kind = settlement.kind();
        List<LoanSettlementLine> lines = settlement.lines();
        Map<UUID, ProductSnapshot> productById = products.lockForStock(Stream.concat(
                        lines.stream().map(LoanSettlementLine::productId),
                        lines.stream()
                                .map(LoanSettlementLine::receivedProductId)
                                .filter(id -> id != null))
                .distinct()
                .toList());
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            LoanSettlementLine line = lines.get(i);
            ProductSnapshot product = product(productById, line.productId(), i);
            SerialLines.check(product, line.equipmentIds(), line.quantity(), i, "lines[" + i + "].equipmentIds", seen);
            if (line.receivedProductId() != null && kind != SettlementKind.SETTLE_LENT) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].receivedProductId", "NOT_ALLOWED", "현물 회수에서만 받는 제품을 따로 정합니다");
            }
            if (kind == SettlementKind.SETTLE_LENT) {
                checkSerialCount(
                        receivedProduct(productById, line, i), line.serialNos().size(), line.quantity(), i);
            } else if (!line.serialNos().isEmpty()) {
                throw BusinessException.invalidField("lines[" + i + "].serialNos", "NOT_ALLOWED", "현물 회수에서만 시리얼을 받습니다");
            }
        }
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(Stream.concat(
                        lines.stream().map(LoanSettlementLine::fromLocationId),
                        lines.stream().map(LoanSettlementLine::toLocationId).filter(id -> id != null))
                .distinct()
                .toList());
        UUID partnerId = settlement.partnerId();
        List<StockKey> outKeys = new ArrayList<>();
        List<StockKey> inKeys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            LoanSettlementLine line = lines.get(i);
            LocationSnapshot from = locationById.get(line.fromLocationId());
            String fromField = "lines[" + i + "].fromLocationId";
            UUID productId = line.productId();
            StockKey out;
            StockKey in = null;
            switch (kind) {
                case REPAY -> {
                    checkInternal(from, fromField);
                    out = new StockKey(productId, from.id(), StockCondition.AVAILABLE, OwnerType.OWN, null);
                }
                case RETURN_BORROWED -> {
                    checkFound(from, fromField);
                    boolean site = LocationSnapshot.CUSTOMER_SITE.equals(from.locationType());
                    if (!from.internal() && !site && !LocationSnapshot.REPAIR.equals(from.locationType())) {
                        throw BusinessException.invalidField(fromField, "NOT_ALLOWED", "자사 창고·수리처·고객사 현장에서만 돌려보냅니다");
                    }
                    if (site && line.stockCondition() != StockCondition.AVAILABLE) {
                        throw BusinessException.invalidField(
                                "lines[" + i + "].stockCondition", "NOT_ALLOWED", "고객사 현장의 재고는 정상 상태입니다");
                    }
                    out = new StockKey(productId, from.id(), line.stockCondition(), OwnerType.THIRD_PARTY, partnerId);
                }
                case CONVERT_BORROWED -> {
                    checkFound(from, fromField);
                    if (!from.internal() && !LocationSnapshot.REPAIR.equals(from.locationType())) {
                        throw BusinessException.invalidField(fromField, "NOT_ALLOWED", "자사 창고·수리처의 재고만 소유를 바꿉니다");
                    }
                    out = new StockKey(productId, from.id(), line.stockCondition(), OwnerType.THIRD_PARTY, partnerId);
                    in = new StockKey(productId, from.id(), line.stockCondition(), OwnerType.OWN, null);
                }
                default -> {
                    checkFound(from, fromField);
                    if (!LocationSnapshot.LOAN_OUT.equals(from.locationType())) {
                        throw BusinessException.invalidField(fromField, "NOT_ALLOWED", "대여처 위치가 아닙니다");
                    }
                    if (!partnerId.equals(from.partnerId())) {
                        throw BusinessException.invalidField(fromField, "PARTNER_MISMATCH", "빌려 간 업체의 대여처 위치가 아닙니다");
                    }
                    out = new StockKey(productId, from.id(), StockCondition.AVAILABLE, OwnerType.OWN, null);
                    if (kind != SettlementKind.CONVERT_LENT) {
                        String toField = "lines[" + i + "].toLocationId";
                        if (line.toLocationId() == null) {
                            throw BusinessException.invalidField(toField, "REQUIRED", "받을 자사 창고 위치를 골라 주세요");
                        }
                        LocationSnapshot to = locationById.get(line.toLocationId());
                        checkInternal(to, toField);
                        if (!to.active()) {
                            throw new BusinessException(
                                    ErrorCode.LOCATION_INACTIVE, null, null, Map.of("locationId", to.id()));
                        }
                        UUID inProductId = line.receivedProductId() == null ? productId : line.receivedProductId();
                        in = new StockKey(inProductId, to.id(), StockCondition.INSPECTION, OwnerType.OWN, null);
                    }
                }
            }
            outKeys.add(out);
            inKeys.add(in);
        }
        ledger.checkCounting(
                Stream.concat(outKeys.stream(), inKeys.stream().filter(k -> k != null))
                        .toList(),
                canCorrectRecords);
        // 상환의 소진 이력이 이 묶음을 가리키도록 묶음을 먼저 저장한다(정산 취소가 이 묶음으로 소진을 되돌린다)
        StockTransaction transaction = ledger.start(
                type(kind),
                date,
                requestId,
                settlement.note(),
                t -> t.from(LOAN_DOCUMENT, settlement.loanDocumentId(), partnerId, null),
                actorId);
        if (kind == SettlementKind.REPAY) {
            allocations.ifAvailable(a -> a.consumeForLoanRepay(
                    settlement.loanDocumentId(),
                    IntStream.range(0, lines.size())
                            .mapToObj(i -> new IssuedStock(
                                    new OwnedProduct(lines.get(i).productId(), OwnerType.OWN, null),
                                    lines.get(i).quantity(),
                                    lines.get(i).equipmentIds()))
                            .toList(),
                    transaction.id(),
                    actorId));
        }
        StockPosting posting = new StockPosting();
        for (int i = 0; i < lines.size(); i++) {
            posting.add(outKeys.get(i), -lines.get(i).quantity());
            if (inKeys.get(i) != null) {
                posting.add(inKeys.get(i), lines.get(i).quantity());
            }
        }
        ledger.apply(posting, date, kind == SettlementKind.REPAY);
        List<EquipmentAt> expected = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            StockKey key = outKeys.get(i);
            for (UUID equipmentId : lines.get(i).equipmentIds()) {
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
        List<NewEquipment> newEquipment = new ArrayList<>();
        if (kind == SettlementKind.SETTLE_LENT) {
            for (int i = 0; i < lines.size(); i++) {
                StockKey key = inKeys.get(i);
                for (String serialNo : lines.get(i).serialNos()) {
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
        }
        List<UUID> received = newEquipment.isEmpty() ? List.of() : correctionEquipment.create(newEquipment, actorId);

        // 짝 줄(같은 장비가 옮겨 감): 매입 전환·대여 회수. 현물 회수는 나가는 장비와 받는 장비가 달라 짝이 아니다
        boolean paired = kind == SettlementKind.CONVERT_BORROWED || kind == SettlementKind.RETURN_LENT;
        List<LedgerEntry> entries = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < lines.size(); i++) {
            LoanSettlementLine line = lines.get(i);
            ProductSnapshot product = productById.get(line.productId());
            StockKey out = outKeys.get(i);
            StockKey in = inKeys.get(i);
            if (paired) {
                if (product.serialManaged()) {
                    for (UUID equipmentId : line.equipmentIds()) {
                        UUID pairId = UUID.randomUUID();
                        entries.add(transaction.line(entries.size() + 1, out, -1, product, equipmentId, pairId, null));
                        entries.add(transaction.line(entries.size() + 1, in, 1, product, equipmentId, pairId, null));
                    }
                } else {
                    UUID pairId = UUID.randomUUID();
                    entries.add(
                            transaction.line(entries.size() + 1, out, -line.quantity(), product, null, pairId, null));
                    entries.add(transaction.line(entries.size() + 1, in, line.quantity(), product, null, pairId, null));
                }
                continue;
            }
            if (product.serialManaged()) {
                for (UUID equipmentId : line.equipmentIds()) {
                    entries.add(transaction.line(entries.size() + 1, out, -1, product, equipmentId, null, null));
                }
            } else {
                entries.add(transaction.line(entries.size() + 1, out, -line.quantity(), product, null, null, null));
            }
            if (in != null) {
                // 현물 회수에서 받는 제품(동급 모델이면 나가는 제품과 다르다)
                ProductSnapshot inProduct = productById.get(in.productId());
                if (inProduct.serialManaged()) {
                    for (int s = 0; s < line.quantity(); s++) {
                        entries.add(transaction.line(
                                entries.size() + 1, in, 1, inProduct, received.get(next++), null, null));
                    }
                } else {
                    entries.add(transaction.line(entries.size() + 1, in, line.quantity(), inProduct, null, null, null));
                }
            }
        }
        List<LedgerEntry> saved = ledger.write(entries);
        String eventType = type(kind).name();
        Set<UUID> arrived = new HashSet<>();
        List<LedgerEvent> arrivals = new ArrayList<>();
        for (LedgerEntry entry : saved) {
            if (entry.equipmentId() != null && entry.quantityDelta() > 0) {
                arrived.add(entry.equipmentId());
                boolean owned = kind == SettlementKind.CONVERT_BORROWED;
                arrivals.add(new LedgerEvent(
                        entry.equipmentId(),
                        eventType,
                        date,
                        entry.locationId(),
                        entry.stockCondition(),
                        entry.id(),
                        settlement.note(),
                        owned ? OwnerType.OWN : null,
                        null));
            }
        }
        if (!arrivals.isEmpty()) {
            equipments.recordLedger(arrivals, actorId);
        }
        List<EndEvent> ended = saved.stream()
                .filter(entry -> entry.equipmentId() != null
                        && entry.quantityDelta() < 0
                        && !arrived.contains(entry.equipmentId()))
                .map(entry -> new EndEvent(entry.equipmentId(), eventType, date, entry.id(), settlement.note()))
                .toList();
        if (!ended.isEmpty()) {
            equipments.recordTransferOut(ended, actorId);
        }
        return transaction.id();
    }

    private static ProductSnapshot receivedProduct(
            Map<UUID, ProductSnapshot> productById, LoanSettlementLine line, int i) {
        if (line.receivedProductId() == null) {
            return productById.get(line.productId());
        }
        ProductSnapshot product = productById.get(line.receivedProductId());
        if (product == null) {
            throw BusinessException.invalidField("lines[" + i + "].receivedProductId", "NOT_FOUND", "없는 제품입니다");
        }
        if (!product.active()) {
            throw new BusinessException(ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", product.id()));
        }
        return product;
    }

    private static TransactionType type(SettlementKind kind) {
        return switch (kind) {
            case REPAY -> TransactionType.LOAN_IN_REPAY;
            case RETURN_BORROWED -> TransactionType.LOAN_IN_RETURN;
            case RETURN_LENT -> TransactionType.LOAN_OUT_RETURN;
            case SETTLE_LENT -> TransactionType.LOAN_OUT_SETTLE;
            case CONVERT_BORROWED, CONVERT_LENT -> TransactionType.OWNERSHIP_TRANSFER;
        };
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
                        "고객사 현장으로 바로 받는 것은 원물 반환 방식 차입만 됩니다. 현물·거래 전환 방식은 차입 직납으로 기록합니다",
                        "INV-40",
                        Map.of("locationId", location.id()));
            }
            if (receipt.projectId() == null) {
                throw BusinessException.invalidField("projectId", "REQUIRED", "고객사 현장으로 받으면 프로젝트를 골라 주세요");
            }
        }
        return site;
    }

    private static void checkFound(LocationSnapshot location, String field) {
        if (location == null) {
            throw BusinessException.invalidField(field, "NOT_FOUND", "없는 위치입니다");
        }
    }

    private static void checkInternal(LocationSnapshot location, String field) {
        checkFound(location, field);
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
