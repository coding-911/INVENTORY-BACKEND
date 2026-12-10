package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LinePrice;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.LinePrices;
import kr.co.unipoint.asset.cost.domain.PriceTerms;
import kr.co.unipoint.asset.cost.domain.TaxType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link LinePrices}의 JdbcClient 구현. 품목 id가 기본 키라 JPA의 merge 저장 대신 SQL로 넣고 고친다. */
@Repository
class JdbcLinePrices implements LinePrices {

    private final JdbcClient jdbc;

    JdbcLinePrices(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, LinePrice> lockAll(Collection<UUID> tradeLineIds) {
        Map<UUID, LinePrice> prices = new HashMap<>();
        if (tradeLineIds.isEmpty()) {
            return prices;
        }
        jdbc.sql("""
                        SELECT * FROM cost.line_prices
                        WHERE trade_line_id IN (:ids)
                        ORDER BY trade_line_id
                        FOR UPDATE
                        """)
                .param("ids", tradeLineIds)
                .query(JdbcLinePrices::price)
                .list()
                .forEach(price -> prices.put(price.tradeLineId(), price));
        return prices;
    }

    @Override
    public void insert(LinePrice price, UUID actorId) {
        PriceTerms terms = price.terms();
        jdbc.sql("""
                        INSERT INTO cost.line_prices
                            (trade_line_id, unit_price, currency, exchange_rate, exchange_rate_date, unit_price_krw,
                             tax_type, attribution_basis, attribution_date, created_by)
                        VALUES (:id, :price, :currency, :rate, :rateDate, :krw, :tax, :basis, :attributionDate, :actor)
                        """).params(values(price)).param("actor", actorId).update();
    }

    @Override
    public boolean update(LinePrice price, UUID actorId) {
        return jdbc.sql("""
                        UPDATE cost.line_prices
                        SET unit_price = :price, currency = :currency, exchange_rate = :rate,
                            exchange_rate_date = :rateDate, unit_price_krw = :krw, tax_type = :tax,
                            attribution_basis = :basis, attribution_date = :attributionDate,
                            updated_at = now(), updated_by = :actor, version = version + 1
                        WHERE trade_line_id = :id AND version = :version
                        """)
                        .params(values(price))
                        .param("actor", actorId)
                        .param("version", price.version())
                        .update()
                == 1;
    }

    @Override
    public void delete(UUID tradeLineId) {
        jdbc.sql("DELETE FROM cost.line_prices WHERE trade_line_id = :id")
                .param("id", tradeLineId)
                .update();
    }

    @Override
    public Map<UUID, LocalDate> lastFulfilled(Collection<UUID> tradeLineIds) {
        Map<UUID, LocalDate> dates = new HashMap<>();
        if (tradeLineIds.isEmpty()) {
            return dates;
        }
        jdbc.sql(FulfilledDates.BY_LINE)
                .param("lineIds", tradeLineIds)
                .query((rs, n) ->
                        dates.put(rs.getObject("line_id", UUID.class), rs.getObject("fulfilled_on", LocalDate.class)))
                .list();
        return dates;
    }

    @Override
    public List<PricedLine> pricedLines(UUID documentId) {
        List<UUID> lineIds =
                jdbc.sql("""
                        SELECT l.id FROM project.trade_lines l
                        JOIN cost.line_prices p ON p.trade_line_id = l.id
                        WHERE l.document_id = :documentId AND l.deleted_at IS NULL
                        """).param("documentId", documentId).query(UUID.class).list();
        if (lineIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, LocalDate> fulfilled = lastFulfilled(lineIds);
        return jdbc.sql("""
                        SELECT p.trade_line_id, p.attribution_basis, p.attribution_date, d.document_date
                        FROM cost.line_prices p
                        JOIN project.trade_lines l ON l.id = p.trade_line_id
                        JOIN project.trade_documents d ON d.id = l.document_id
                        WHERE p.trade_line_id IN (:ids)
                        """)
                .param("ids", lineIds)
                .query((rs, n) -> {
                    UUID id = rs.getObject("trade_line_id", UUID.class);
                    LinePriceBasis basis = LinePriceBasis.valueOf(rs.getString("attribution_basis"));
                    LocalDate on = switch (basis) {
                        case DOCUMENT_DATE -> rs.getObject("document_date", LocalDate.class);
                        case FULFILLED_DATE -> fulfilled.get(id);
                        case MANUAL -> rs.getObject("attribution_date", LocalDate.class);
                    };
                    return new PricedLine(id, basis, on);
                })
                .list();
    }

    private static Map<String, Object> values(LinePrice price) {
        PriceTerms terms = price.terms();
        Map<String, Object> values = new HashMap<>();
        values.put("id", price.tradeLineId());
        values.put("price", terms.amount());
        values.put("currency", terms.currency());
        values.put("rate", terms.exchangeRate());
        values.put("rateDate", terms.exchangeRateDate());
        values.put("krw", terms.krw());
        values.put("tax", price.taxType() == null ? null : price.taxType().name());
        values.put("basis", price.basis().name());
        values.put("attributionDate", price.attributionDate());
        return values;
    }

    private static LinePrice price(ResultSet rs, int rowNum) throws SQLException {
        String tax = rs.getString("tax_type");
        return new LinePrice(
                rs.getObject("trade_line_id", UUID.class),
                new PriceTerms(
                        rs.getObject("unit_price", BigDecimal.class),
                        rs.getString("currency").trim(),
                        rs.getObject("exchange_rate", BigDecimal.class),
                        rs.getObject("exchange_rate_date", LocalDate.class)),
                tax == null ? null : TaxType.valueOf(tax),
                LinePriceBasis.valueOf(rs.getString("attribution_basis")),
                rs.getObject("attribution_date", LocalDate.class),
                rs.getInt("version"));
    }
}
