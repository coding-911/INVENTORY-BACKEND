package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import kr.co.unipoint.asset.cost.application.CurrencyQueries;
import kr.co.unipoint.asset.cost.application.CurrencyView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code cost.currencies} 읽기. 통화는 몇 개뿐인 코드 표라 페이지가 없다. 소프트 삭제가 없는 표다(쓰지 않으면 끈다). */
@Component
class JdbcCurrencyQueries implements CurrencyQueries {

    private static final String COLUMNS = "SELECT code, name, minor_unit, is_active FROM cost.currencies\n";

    private final JdbcClient jdbc;

    JdbcCurrencyQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CurrencyView> findAll(Boolean active) {
        if (active == null) {
            return jdbc.sql(COLUMNS + "ORDER BY code")
                    .query(JdbcCurrencyQueries::currency)
                    .list();
        }
        return jdbc.sql(COLUMNS + "WHERE is_active = :active ORDER BY code")
                .param("active", active)
                .query(JdbcCurrencyQueries::currency)
                .list();
    }

    @Override
    public Optional<CurrencyView> findByCode(String code) {
        return jdbc.sql(COLUMNS + "WHERE code = :code")
                .param("code", code)
                .query(JdbcCurrencyQueries::currency)
                .optional();
    }

    private static CurrencyView currency(ResultSet rs, int rowNum) throws SQLException {
        return new CurrencyView(
                rs.getString("code"), rs.getString("name"), rs.getInt("minor_unit"), rs.getBoolean("is_active"));
    }
}
