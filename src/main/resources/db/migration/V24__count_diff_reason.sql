-- 실사 조정 처리의 사유 코드는 COUNT_DIFF다(테이블 정의서 stock_transactions.reason_code). 출처 종류(STOCK_COUNT)를 사유로 적었던 행을 고친다.
UPDATE inventory.stock_transactions SET reason_code = 'COUNT_DIFF'
WHERE transaction_type = 'ADJUSTMENT' AND reason_code = 'STOCK_COUNT';
