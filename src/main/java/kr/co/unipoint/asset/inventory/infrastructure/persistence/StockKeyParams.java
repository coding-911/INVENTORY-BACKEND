package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

/**
 * 재고 키 여러 개를 SQL 배열 파라미터 다섯 개(:p 제품, :l 위치, :c 상태, :o 소유 구분, :op 소유 업체)로 넘긴다. SQL에서는 {@link #UNNEST}로 펼쳐 키
 * 하나를 한 행으로 쓴다. 소유 업체는 NULL일 수 있어 {@code IS NOT DISTINCT FROM}으로 맞춘다.
 */
final class StockKeyParams {

    static final String UNNEST =
            "unnest(CAST(:p AS uuid[]), CAST(:l AS uuid[]), CAST(:c AS text[]), CAST(:o AS text[]), CAST(:op AS uuid[]))";

    /** 별칭 {@code alias}의 키 열과 {@code k}(펼친 키)가 같은지. */
    static String matches(String alias) {
        return alias + ".product_id = k.p AND " + alias + ".location_id = k.l AND " + alias
                + ".stock_condition = k.c AND " + alias + ".owner_type = k.o AND " + alias
                + ".owner_partner_id IS NOT DISTINCT FROM k.op";
    }

    private StockKeyParams() {}

    static StatementSpec bind(StatementSpec spec, Collection<StockKey> keys) {
        List<StockKey> list = List.copyOf(keys);
        return spec.param("p", strings(list.stream().map(k -> k.productId()).toList()))
                .param("l", strings(list.stream().map(k -> k.locationId()).toList()))
                .param("c", list.stream().map(k -> k.condition().name()).toArray(String[]::new))
                .param("o", list.stream().map(k -> k.ownerType().name()).toArray(String[]::new))
                .param("op", strings(list.stream().map(k -> k.ownerPartnerId()).toList()));
    }

    static String[] strings(List<UUID> ids) {
        return ids.stream().map(id -> id == null ? null : id.toString()).toArray(String[]::new);
    }

    /** {@code product_id, location_id, stock_condition, owner_type, owner_partner_id} 열을 읽는다. */
    static StockKey read(ResultSet rs) throws SQLException {
        return new StockKey(
                rs.getObject("product_id", UUID.class),
                rs.getObject("location_id", UUID.class),
                StockCondition.valueOf(rs.getString("stock_condition")),
                OwnerType.valueOf(rs.getString("owner_type")),
                rs.getObject("owner_partner_id", UUID.class));
    }
}
