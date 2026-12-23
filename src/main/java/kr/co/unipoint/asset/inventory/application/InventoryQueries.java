package kr.co.unipoint.asset.inventory.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 재고·처리 이력 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface InventoryQueries {

    /** {@code locked}는 false로 채운다(서비스가 채운다). */
    CutoverView findCutover();

    /** 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<StockBalanceView> findStock(StockFilter filter, StockGrouping grouping, Pageable pageable);

    /** 재고가 없는 창고도 준다. {@code keyword}는 창고 코드·이름(null이면 모두). 정렬할 수 없는 항목이면 400. */
    Page<WarehouseStockView> findStockByWarehouse(String keyword, Pageable pageable);

    /** 줄({@code lines})은 null. 정렬할 수 없는 항목이면 400. */
    Page<StockTransactionView> findTransactions(TransactionFilter filter, Pageable pageable);

    /** 줄은 빈 목록으로 채운다({@link #findLines}로 따로 읽는다). */
    Optional<StockTransactionView> findTransaction(UUID id);

    /** 줄마다 한 행. 장비 시리얼은 null로 채운다. 정렬할 수 없는 항목이면 400. */
    Page<StockTransactionLineView> findTransactionLines(TransactionFilter filter, Pageable pageable);

    /** 줄 번호 순서. 장비 시리얼은 null로 채운다(서비스가 장비 모듈에 물어 채운다). */
    List<LedgerLineView> findLines(UUID transactionId);
}
