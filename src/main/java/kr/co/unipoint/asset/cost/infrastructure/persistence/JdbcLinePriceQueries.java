package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.cost.application.LinePriceQueries;
import kr.co.unipoint.asset.cost.application.LinePriceView;
import kr.co.unipoint.asset.cost.application.TradeDocumentPricesView;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.LinePrices;
import kr.co.unipoint.asset.cost.domain.TaxType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link LinePriceQueries}의 JdbcClient 구현. 품목·문서 일자는 project 테이블을 읽는다(조회 JOIN, directory-structure 5절). */
@Repository
class JdbcLinePriceQueries implements LinePriceQueries {

    private final JdbcClient jdbc;
    private final LinePrices prices;

    JdbcLinePriceQueries(JdbcClient jdbc, LinePrices prices) {
        this.jdbc = jdbc;
        this.prices = prices;
    }

    @Override
    public Optional<TradeDocumentPricesView> findDocument(UUID documentId) {
        Optional<LocalDate> documentDate =
                jdbc.sql("""
                        SELECT document_date FROM project.trade_documents WHERE id = :id AND deleted_at IS NULL
                        """).param("id", documentId).query(LocalDate.class).optional();
        if (documentDate.isEmpty()) {
            return Optional.empty();
        }
        List<Row> rows = jdbc.sql("""
                        SELECT l.id, l.line_no, l.quantity, p.unit_price, p.currency, p.exchange_rate,
                               p.exchange_rate_date, p.unit_price_krw, p.tax_type, p.attribution_basis,
                               p.attribution_date, p.version
                        FROM project.trade_lines l
                        LEFT JOIN cost.line_prices p ON p.trade_line_id = l.id
                        WHERE l.document_id = :id AND l.deleted_at IS NULL
                        ORDER BY l.line_no
                        """)
                .param("id", documentId)
                .query((rs, n) -> {
                    String basis = rs.getString("attribution_basis");
                    String tax = rs.getString("tax_type");
                    String currency = rs.getString("currency");
                    return new Row(
                            rs.getObject("id", UUID.class),
                            rs.getInt("line_no"),
                            rs.getInt("quantity"),
                            rs.getObject("unit_price", BigDecimal.class),
                            currency == null ? null : currency.trim(),
                            rs.getObject("exchange_rate", BigDecimal.class),
                            rs.getObject("exchange_rate_date", LocalDate.class),
                            rs.getObject("unit_price_krw", BigDecimal.class),
                            tax == null ? null : TaxType.valueOf(tax),
                            basis == null ? null : LinePriceBasis.valueOf(basis),
                            rs.getObject("attribution_date", LocalDate.class),
                            rs.getObject("version", Integer.class));
                })
                .list();
        // 단가가 없는 품목도 마지막 처리일을 준다. 화면이 마지막 처리일 기준 귀속월의 마감을 미리 알린다
        Map<UUID, LocalDate> fulfilled =
                prices.lastFulfilled(rows.stream().map(Row::id).toList());
        ClosedPeriods closed = ClosedPeriods.read(jdbc);
        List<LinePriceView> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        int missing = 0;
        for (Row row : rows) {
            if (row.unitPrice() == null) {
                missing++;
                lines.add(new LinePriceView(
                        row.id(),
                        row.lineNo(),
                        fulfilled.get(row.id()),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false,
                        null));
                continue;
            }
            LocalDate on = switch (row.basis()) {
                case DOCUMENT_DATE -> documentDate.get();
                case FULFILLED_DATE -> fulfilled.get(row.id());
                case MANUAL -> row.attributionDate();
            };
            String period = ClosedPeriods.period(on);
            BigDecimal amount = row.unitPriceKrw()
                    .multiply(BigDecimal.valueOf(row.quantity()))
                    .setScale(0, RoundingMode.HALF_UP)
                    .setScale(2);
            total = total.add(amount);
            lines.add(new LinePriceView(
                    row.id(),
                    row.lineNo(),
                    fulfilled.get(row.id()),
                    row.unitPrice(),
                    row.currency(),
                    row.exchangeRate(),
                    row.exchangeRateDate(),
                    row.unitPriceKrw(),
                    amount,
                    row.taxType(),
                    row.basis(),
                    row.attributionDate(),
                    period,
                    closed.contains(period),
                    row.version()));
        }
        return Optional.of(new TradeDocumentPricesView(documentId, total, missing, lines));
    }

    private record Row(
            UUID id,
            int lineNo,
            int quantity,
            BigDecimal unitPrice,
            String currency,
            BigDecimal exchangeRate,
            LocalDate exchangeRateDate,
            BigDecimal unitPriceKrw,
            TaxType taxType,
            LinePriceBasis basis,
            LocalDate attributionDate,
            Integer version) {}
}
