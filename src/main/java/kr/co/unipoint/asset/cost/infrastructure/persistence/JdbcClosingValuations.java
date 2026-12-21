package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.time.YearMonth;
import java.util.List;
import kr.co.unipoint.asset.cost.domain.ClosingValuations;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link ClosingValuations}의 JdbcClient 구현. 한 번에 넣는다(배열 → 행). */
@Repository
class JdbcClosingValuations implements ClosingValuations {

    private final JdbcClient jdbc;

    JdbcClosingValuations(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(YearMonth period, int snapshotVersion, List<Row> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO cost.closing_valuations
                            (period, snapshot_version, product_id, location_id, quantity, unknown_quantity,
                             moving_average_krw)
                        SELECT :period, :version, r.p, r.l, r.q, r.u, r.a
                        FROM unnest(CAST(:p AS uuid[]), CAST(:l AS uuid[]), CAST(:q AS integer[]),
                                    CAST(:u AS integer[]), CAST(:a AS numeric[])) AS r(p, l, q, u, a)
                        """)
                .param("period", period.toString())
                .param("version", snapshotVersion)
                .param("p", rows.stream().map(r -> r.productId().toString()).toArray(String[]::new))
                .param("l", rows.stream().map(r -> r.locationId().toString()).toArray(String[]::new))
                .param(
                        "q",
                        rows.stream().map(r -> Integer.toString(r.quantity())).toArray(String[]::new))
                .param(
                        "u",
                        rows.stream()
                                .map(r -> Integer.toString(r.unknownQuantity()))
                                .toArray(String[]::new))
                .param(
                        "a",
                        rows.stream()
                                .map(r -> r.movingAverageKrw() == null
                                        ? null
                                        : r.movingAverageKrw().toPlainString())
                                .toArray(String[]::new))
                .update();
    }
}
