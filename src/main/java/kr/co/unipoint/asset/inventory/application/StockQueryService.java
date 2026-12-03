package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 재고 목록, 처리 묶음 목록·상세 (API 목록 "재고 목록", "처리 묶음 …"). 현재 재고 테이블과 원장을 그대로 읽는다(INV-01). */
@Service
public class StockQueryService {

    private final InventoryQueries queries;
    private final SerialEquipments equipments;

    StockQueryService(InventoryQueries queries, SerialEquipments equipments) {
        this.queries = queries;
        this.equipments = equipments;
    }

    @Transactional(readOnly = true)
    public Page<StockBalanceView> stock(StockFilter filter, StockGrouping grouping, Pageable pageable) {
        return queries.findStock(filter, grouping, pageable);
    }

    @Transactional(readOnly = true)
    public Page<StockTransactionView> transactions(TransactionFilter filter, Pageable pageable) {
        return queries.findTransactions(filter, pageable);
    }

    /** 줄마다 한 행. 페이지의 장비 시리얼은 장비 모듈에 한 번에 묻는다. */
    @Transactional(readOnly = true)
    public Page<StockTransactionLineView> lines(TransactionFilter filter, Pageable pageable) {
        Page<StockTransactionLineView> page = queries.findTransactionLines(filter, pageable);
        List<UUID> equipmentIds = page.stream()
                .map(row -> row.line().equipment())
                .filter(Objects::nonNull)
                .map(Refs.EquipmentRef::id)
                .distinct()
                .toList();
        Map<UUID, String> serials = equipmentIds.isEmpty() ? Map.of() : equipments.serialsOf(equipmentIds);
        return page.map(row -> row.withSerial(serials));
    }

    /** 줄 번호 순서로 줄을 붙인다. 장비 시리얼은 장비 모듈에 한 번에 묻는다. 없으면 404. */
    @Transactional(readOnly = true)
    public StockTransactionView transaction(UUID id) {
        StockTransactionView view =
                queries.findTransaction(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<LedgerLineView> lines = queries.findLines(id);
        List<UUID> equipmentIds = lines.stream()
                .map(LedgerLineView::equipment)
                .filter(Objects::nonNull)
                .map(Refs.EquipmentRef::id)
                .distinct()
                .toList();
        Map<UUID, String> serials = equipmentIds.isEmpty() ? Map.of() : equipments.serialsOf(equipmentIds);
        return view.withLines(lines, serials);
    }
}
