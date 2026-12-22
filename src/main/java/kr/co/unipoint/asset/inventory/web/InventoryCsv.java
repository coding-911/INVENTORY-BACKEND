package kr.co.unipoint.asset.inventory.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.LedgerLineView;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.TransactionRef;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;
import kr.co.unipoint.asset.inventory.application.StockBalanceView;
import kr.co.unipoint.asset.inventory.application.StockGrouping;
import kr.co.unipoint.asset.inventory.application.StockTransactionLineView;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 재고 목록·처리 이력(품목별) 내보내기의 열 (TB11). 열과 한글 이름은 프론트 화면(재고 목록, 처리 이력 품목별 보기)과 같다. 화면의 코드표
 * ({@code inventory.ts})를 옮겨 둔 것이라 화면 이름이 바뀌면 같이 고친다.
 */
final class InventoryCsv {

    private static final List<StockCondition> CONDITIONS = Arrays.asList(StockCondition.values());

    private InventoryCsv() {}

    static String fileName(StockGrouping grouping) {
        return switch (grouping) {
            case PRODUCT -> "재고_제품별";
            case LOCATION -> "재고_위치별";
            case NONE -> "재고";
        };
    }

    static List<String> stockHeader(StockGrouping grouping) {
        List<String> header = new ArrayList<>();
        switch (grouping) {
            case PRODUCT -> header.addAll(List.of("Item Code", "제품명", "단위", "배정", "배정 가능"));
            case LOCATION -> header.addAll(List.of("위치", "위치 이름", "창고"));
            case NONE -> {
                header.addAll(List.of("Item Code", "제품명", "단위", "위치", "위치 이름", "창고", "상태", "소유", "수량"));
                return header;
            }
        }
        CONDITIONS.forEach(c -> header.add(condition(c)));
        header.add("합계");
        return header;
    }

    static List<Object> stockRow(StockGrouping grouping, StockBalanceView row) {
        List<Object> cells = new ArrayList<>();
        ProductRef product = row.product();
        LocationRef location = row.location();
        WarehouseRef warehouse = row.warehouse();
        switch (grouping) {
            case PRODUCT ->
                cells.addAll(Arrays.asList(
                        product.itemCode(),
                        product.productName(),
                        product.unit(),
                        row.allocatedQuantity(),
                        row.allocatableQuantity()));
            case LOCATION ->
                cells.addAll(Arrays.asList(
                        location.locationCode(),
                        location.locationName(),
                        warehouse == null ? null : warehouse.warehouseName()));
            case NONE -> {
                cells.addAll(Arrays.asList(
                        product.itemCode(),
                        product.productName(),
                        product.unit(),
                        location.locationCode(),
                        location.locationName(),
                        warehouse == null ? null : warehouse.warehouseName(),
                        condition(row.stockCondition()),
                        owner(row.ownerType(), row.ownerPartner()),
                        row.quantity()));
                return cells;
            }
        }
        CONDITIONS.forEach(c -> cells.add(
                row.conditionQuantities() == null
                        ? 0L
                        : row.conditionQuantities().getOrDefault(c, 0L)));
        cells.add(row.quantity());
        return cells;
    }

    static final List<String> LINE_HEADER =
            List.of("처리 번호", "유형", "처리 날짜", "Item Code", "제품명", "단위", "위치", "상태", "소유", "수량", "시리얼", "취소");

    /** 처리 줄 하나. 제품은 처리할 때의 Item Code·제품명이다(화면과 같다). 수량은 부호 있는 정수. */
    static List<Object> lineRow(StockTransactionLineView row) {
        TransactionRef transaction = row.transaction();
        LedgerLineView line = row.line();
        String cancelled =
                row.correctedByTransactionId() != null ? "정정됨" : row.reversedByTransactionId() != null ? "취소됨" : null;
        return Arrays.asList(
                transaction.transactionNo(),
                transactionType(transaction.transactionType()),
                transaction.businessDate(),
                line.itemCodeSnapshot(),
                line.productNameSnapshot(),
                line.product() == null ? null : line.product().unit(),
                line.location() == null ? null : line.location().locationCode(),
                condition(line.stockCondition()),
                owner(line.ownerType(), line.ownerPartner()),
                line.quantityDelta(),
                line.equipment() == null
                        ? null
                        : line.equipment().serialNo() == null
                                ? "미확인"
                                : line.equipment().serialNo(),
                cancelled);
    }

    static String condition(StockCondition value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case AVAILABLE -> "정상";
            case INSPECTION -> "검수 대기";
            case DEFECTIVE -> "불량";
            case IN_REPAIR -> "수리 중";
        };
    }

    static String owner(OwnerType type, PartnerRef partner) {
        if (type == null) {
            return null;
        }
        return type == OwnerType.THIRD_PARTY ? "타사(" + (partner == null ? "" : partner.partnerName()) + ")" : "자사";
    }

    /** 처리 유형. 화면 이름이 다른 유형(발주 없이 입고·위치 옮기기·처리 취소)은 화면 이름이다. */
    static String transactionType(TransactionType type) {
        return switch (type) {
            case OPENING -> "초기 재고";
            case RECEIPT -> "입고";
            case UNPLANNED_RECEIPT -> "발주 없이 입고";
            case ISSUE -> "출고";
            case TRANSFER -> "위치 옮기기";
            case ADJUSTMENT -> "재고 조정";
            case CUSTOMER_RETURN -> "고객 반품 입고";
            case INSPECTION_RESULT -> "검수 판정";
            case SUPPLIER_RETURN -> "공급사 반품 출고";
            case REPAIR_OUT -> "수리 출고";
            case REPAIR_IN -> "수리 입고";
            case EXCHANGE -> "교체";
            case DISPOSAL -> "폐기";
            case LOAN_IN_RECEIPT -> "차입 입고";
            case LOAN_IN_REPAY -> "차입 상환 출고";
            case LOAN_IN_RETURN -> "차입 반환 출고";
            case TEMP_INSTALL -> "임시 설치";
            case LOAN_OUT_ISSUE -> "대여 출고";
            case LOAN_OUT_RETURN -> "대여 회수 입고";
            case LOAN_OUT_SETTLE -> "현물 회수 입고";
            case OWNERSHIP_TRANSFER -> "소유 전환";
            case REVERSAL -> "처리 취소";
        };
    }
}
