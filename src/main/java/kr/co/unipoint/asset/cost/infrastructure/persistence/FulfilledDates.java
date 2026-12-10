package kr.co.unipoint.asset.cost.infrastructure.persistence;

/** 거래 품목의 마지막 처리일 SQL (#103 귀속 기준 {@code FULFILLED_DATE}). 단가 저장과 조회가 같이 쓴다. */
final class FulfilledDates {

    /**
     * {@code line_id}(거래 품목)마다 마지막 처리일 {@code fulfilled_on}: 취소(역분개)되지 않은 입고·출고 원장 행의 업무 날짜와, 반영된 직납·납품 회차의 날짜 중
     * 가장 늦은 날. {@code :lineIds}로 품목을 받는다.
     */
    static final String BY_LINE = """
            SELECT x.line_id, max(x.on_date) AS fulfilled_on
            FROM (
                SELECT e.trade_line_id AS line_id, e.business_date AS on_date
                FROM inventory.ledger_entries e
                WHERE e.trade_line_id IN (:lineIds)
                  AND e.reversal_of_entry_id IS NULL
                  AND NOT EXISTS (SELECT 1 FROM inventory.ledger_entries r WHERE r.reversal_of_entry_id = e.id)
                UNION ALL
                SELECT dl.sales_line_id, d.delivery_date
                FROM delivery.delivery_lines dl
                JOIN delivery.deliveries d ON d.id = dl.delivery_id AND d.status = 'POSTED'
                WHERE dl.sales_line_id IN (:lineIds)
                UNION ALL
                SELECT dl.purchase_line_id, d.delivery_date
                FROM delivery.delivery_lines dl
                JOIN delivery.deliveries d ON d.id = dl.delivery_id AND d.status = 'POSTED'
                WHERE dl.purchase_line_id IN (:lineIds)
            ) x
            GROUP BY x.line_id
            """;

    private FulfilledDates() {}
}
