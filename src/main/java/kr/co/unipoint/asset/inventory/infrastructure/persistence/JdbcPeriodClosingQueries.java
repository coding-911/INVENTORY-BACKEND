package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.application.PeriodClosingQueries;
import kr.co.unipoint.asset.inventory.application.PeriodClosingView.ClosingEvent;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PeriodClosingQueries} 구현. 달은 한 해에 열두 행이라 모두 읽는다. 이력은 {@code ix_period_closing_events_period}, 실사는 상태 조건만이라 끝나지
 * 않은 것이 적다.
 */
@Component
class JdbcPeriodClosingQueries implements PeriodClosingQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcClient jdbc;

    JdbcPeriodClosingQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LocalDate> cutoverDate() {
        return jdbc.sql("SELECT cutover_date FROM inventory.cutover WHERE id = 1")
                .query((rs, n) -> Optional.ofNullable(rs.getObject("cutover_date", LocalDate.class)))
                .optional()
                .flatMap(date -> date);
    }

    @Override
    public List<Row> rows() {
        return jdbc.sql("""
                        SELECT c.period, c.status, c.closed_at, c.closed_by, u.name AS closed_by_name, c.snapshot_version
                        FROM inventory.period_closings c
                        LEFT JOIN auth.users u ON u.id = c.closed_by
                        ORDER BY c.period
                        """)
                .query((rs, n) -> new Row(
                        rs.getString("period"),
                        rs.getString("status"),
                        seoul(rs.getObject("closed_at", OffsetDateTime.class)),
                        user(rs, "closed_by", "closed_by_name"),
                        rs.getInt("snapshot_version")))
                .list();
    }

    @Override
    public List<PeriodEvent> events() {
        return jdbc.sql("""
                        SELECT e.period, e.action, e.reason, e.acted_by, u.name AS acted_by_name, e.acted_at
                        FROM inventory.period_closing_events e
                        LEFT JOIN auth.users u ON u.id = e.acted_by
                        ORDER BY e.period, e.acted_at, e.id
                        """)
                .query((rs, n) -> new PeriodEvent(
                        rs.getString("period"),
                        new ClosingEvent(
                                rs.getString("action"),
                                rs.getString("reason"),
                                user(rs, "acted_by", "acted_by_name"),
                                seoul(rs.getObject("acted_at", OffsetDateTime.class)))))
                .list();
    }

    @Override
    public List<UnfinishedCount> unfinishedCounts() {
        return jdbc.sql("""
                        SELECT count_no, base_date FROM inventory.stock_counts
                        WHERE status IN ('PREPARED', 'IN_PROGRESS', 'REVIEW')
                        ORDER BY count_no
                        """)
                .query((rs, n) ->
                        new UnfinishedCount(rs.getString("count_no"), rs.getObject("base_date", LocalDate.class)))
                .list();
    }

    private static UserRef user(ResultSet rs, String idColumn, String nameColumn) throws SQLException {
        UUID id = rs.getObject(idColumn, UUID.class);
        return id == null ? null : new UserRef(id, rs.getString(nameColumn));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
