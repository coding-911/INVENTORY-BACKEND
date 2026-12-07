package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import kr.co.unipoint.asset.inventory.domain.ClosingRecords;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ClosingRecords} 구현. 권고 잠금 키는 (7301, 연×100+월)이고 마감·해제 순서는 (7301, 0)이다. 스냅샷은 원장 전체를 날짜로 걸러 합친다(달마다 한 번).
 */
@Component
class JdbcClosingRecords implements ClosingRecords {

    /** 월 마감 권고 잠금의 첫 키. 다른 권고 잠금과 겹치지 않게 모듈마다 정한 값을 쓴다. */
    private static final int LOCK_CLASS = 7301;

    private final JdbcClient jdbc;

    JdbcClosingRecords(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean lockForPosting(YearMonth period) {
        jdbc.sql("SELECT pg_advisory_xact_lock_shared(:cls, :key)")
                .param("cls", LOCK_CLASS)
                .param("key", key(period))
                .query()
                .listOfRows();
        return isClosed(period);
    }

    @Override
    public boolean isClosed(YearMonth period) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM inventory.period_closings WHERE period = :period AND status = 'CLOSED')
                        """)
                .param("period", period.toString())
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean lockClosed(YearMonth period) {
        return jdbc.sql("SELECT status FROM inventory.period_closings WHERE period = :period FOR SHARE")
                .param("period", period.toString())
                .query(String.class)
                .optional()
                .map("CLOSED"::equals)
                .orElse(false);
    }

    @Override
    public void lockClosingOrder() {
        lock(0);
    }

    @Override
    public void lockForClosing(YearMonth period) {
        lock(key(period));
    }

    @Override
    public boolean anyClosedAfter(YearMonth period) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM inventory.period_closings WHERE period > :period AND status = 'CLOSED')
                        """)
                .param("period", period.toString())
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<String> unfinishedCountNumbers(LocalDate through) {
        return jdbc.sql("""
                        SELECT count_no FROM inventory.stock_counts
                        WHERE base_date <= :through AND status IN ('PREPARED', 'IN_PROGRESS', 'REVIEW')
                        ORDER BY count_no
                        """).param("through", through).query(String.class).list();
    }

    @Override
    public int saveSnapshot(YearMonth period, int snapshotVersion) {
        return jdbc.sql("""
                        INSERT INTO inventory.monthly_stock_snapshots
                            (period, snapshot_version, product_id, location_id, stock_condition, owner_type, owner_partner_id,
                             quantity)
                        SELECT :period, :version, product_id, location_id, stock_condition, owner_type, owner_partner_id,
                               sum(quantity_delta)
                        FROM inventory.ledger_entries
                        WHERE business_date <= :through
                        GROUP BY product_id, location_id, stock_condition, owner_type, owner_partner_id
                        HAVING sum(quantity_delta) <> 0
                        """)
                .param("period", period.toString())
                .param("version", snapshotVersion)
                .param("through", period.atEndOfMonth())
                .update();
    }

    private void lock(int key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:cls, :key)")
                .param("cls", LOCK_CLASS)
                .param("key", key)
                .query()
                .listOfRows();
    }

    private static int key(YearMonth period) {
        return period.getYear() * 100 + period.getMonthValue();
    }
}
