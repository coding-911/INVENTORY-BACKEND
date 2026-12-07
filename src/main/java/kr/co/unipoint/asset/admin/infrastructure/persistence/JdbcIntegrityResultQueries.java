package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.admin.application.AdminRefs;
import kr.co.unipoint.asset.admin.application.IntegrityResultFilter;
import kr.co.unipoint.asset.admin.application.IntegrityResultQueries;
import kr.co.unipoint.asset.admin.application.IntegrityResultView;
import kr.co.unipoint.asset.admin.domain.IntegrityCheck;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** {@code admin.integrity_check_results} 읽기. 마지막 발견 시각 내림차순 고정(정렬 바꾸기 없음). 행이 적어(어긋난 것만 남는다) 따로 인덱스를 두지 않는다. */
@Component
class JdbcIntegrityResultQueries implements IntegrityResultQueries {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final TypeReference<Map<String, Object>> DETAIL = new TypeReference<>() {};

    /**
     * 한 페이지(최대 50행)의 대상을 사람이 읽는 이름으로 바꾸는 JOIN. 대상 키는 종류마다 모양이 달라 종류가 맞을 때만 uuid로 바꾼다(CASE).
     * 재고 키·제품은 detail의 {@code productId}·{@code locationId}·{@code ownerPartnerId}, 원장 쌍은 {@code transactionId}를 쓴다.
     */
    private static final String LABELS = """
            SELECT r.id, r.check_code, r.target_type, r.target_key, r.detail::text AS detail, r.first_found_at,
                   r.last_found_at, r.resolved_at,
                   p.id AS product_id, p.item_code, p.product_name, loc.location_code, loc.location_name,
                   op.partner_name AS owner_name, e.id AS equipment_id, e.serial_no, t.id AS transaction_id, t.transaction_no,
                   d.id AS document_id, d.document_no
            FROM r
            LEFT JOIN equipment.equipment e
                   ON e.id = CASE WHEN r.target_type = 'EQUIPMENT' THEN r.target_key::uuid END
            LEFT JOIN inventory.stock_transactions t
                   ON t.id = CASE r.target_type WHEN 'STOCK_TRANSACTION' THEN r.target_key::uuid
                                                WHEN 'LEDGER_PAIR' THEN (r.detail ->> 'transactionId')::uuid END
            LEFT JOIN project.trade_lines tl
                   ON tl.id = CASE WHEN r.target_type = 'TRADE_LINE' THEN r.target_key::uuid END
            LEFT JOIN project.trade_documents d
                   ON d.id = CASE r.target_type WHEN 'TRADE_LINE' THEN tl.document_id
                                                WHEN 'TRADE_DOCUMENT' THEN split_part(r.target_key, '|', 1)::uuid END
            LEFT JOIN product.products p
                   ON p.id = coalesce((r.detail ->> 'productId')::uuid,
                                      CASE WHEN r.target_type = 'PRODUCT' THEN r.target_key::uuid END, e.product_id)
            LEFT JOIN warehouse.locations loc ON loc.id = (r.detail ->> 'locationId')::uuid
            LEFT JOIN partner.partners op ON op.id = (r.detail ->> 'ownerPartnerId')::uuid
            ORDER BY r.last_found_at DESC, r.id DESC
            """;

    private static final Map<String, String> CONDITIONS =
            Map.of("AVAILABLE", "정상", "INSPECTION", "검수 대기", "DEFECTIVE", "불량", "IN_REPAIR", "수리 중");

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcIntegrityResultQueries(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Page<IntegrityResultView> findPage(IntegrityResultFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        if (filter.openOnly()) {
            conditions.add("resolved_at IS NULL");
        }
        if (filter.checkCode() != null) {
            conditions.add("check_code = :checkCode");
        }
        if (filter.targetType() != null) {
            conditions.add("target_type = :targetType");
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        long total = bind(jdbc.sql("SELECT count(*) FROM admin.integrity_check_results" + where), filter)
                .query(Long.class)
                .single();
        List<IntegrityResultView> items = total == 0
                ? List.of()
                : bind(
                                jdbc.sql("""
                                        WITH r AS (
                                            SELECT * FROM admin.integrity_check_results
                                        """ + where
                                        + " ORDER BY last_found_at DESC, id DESC LIMIT :limit OFFSET :offset)\n"
                                        + LABELS),
                                filter)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(this::result)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec spec, IntegrityResultFilter filter) {
        if (filter.checkCode() != null) {
            spec = spec.param("checkCode", filter.checkCode().name());
        }
        if (filter.targetType() != null) {
            spec = spec.param("targetType", filter.targetType());
        }
        return spec;
    }

    private IntegrityResultView result(ResultSet rs, int rowNum) throws SQLException {
        IntegrityCheck check = IntegrityCheck.valueOf(rs.getString("check_code"));
        String type = rs.getString("target_type");
        String key = rs.getString("target_key");
        Map<String, Object> detail = json.readValue(rs.getString("detail"), DETAIL);
        return new IntegrityResultView(
                rs.getObject("id", UUID.class),
                check.name(),
                check.title(),
                type,
                key,
                label(rs, type, key, detail),
                target(rs, type),
                check.summarize(detail),
                detail,
                seoul(rs.getObject("first_found_at", OffsetDateTime.class)),
                seoul(rs.getObject("last_found_at", OffsetDateTime.class)),
                seoul(rs.getObject("resolved_at", OffsetDateTime.class)));
    }

    /** 이름을 못 찾으면(지워졌거나 열 화면이 없는 대상) 종류와 키를 그대로 보인다. */
    private static String label(ResultSet rs, String type, String key, Map<String, Object> detail) throws SQLException {
        String product = rs.getString("item_code") == null
                ? null
                : rs.getString("item_code") + " " + rs.getString("product_name");
        String label = switch (type) {
            case "STOCK_KEY" -> stockKey(rs, product, detail);
            case "PERIOD_STOCK_KEY" -> detail.get("period") + " · " + stockKey(rs, product, detail);
            case "EQUIPMENT" ->
                product == null
                        ? null
                        : product + " · 시리얼 " + Objects.requireNonNullElse(rs.getString("serial_no"), "미확인");
            case "STOCK_TRANSACTION", "LEDGER_PAIR" -> rs.getString("transaction_no");
            case "TRADE_LINE", "TRADE_DOCUMENT" ->
                rs.getString("document_no") == null ? null : join(rs.getString("document_no"), product);
            case "PRODUCT" -> product;
            default -> null;
        };
        return label != null ? label : type + " " + key;
    }

    private static String stockKey(ResultSet rs, String product, Map<String, Object> detail) throws SQLException {
        String location = rs.getString("location_code") == null
                ? null
                : rs.getString("location_code") + " " + rs.getString("location_name");
        Object condition = detail.get("stockCondition");
        String owner = "OWN".equals(detail.get("ownerType"))
                ? "자사"
                : "타사(" + Objects.requireNonNullElse(rs.getString("owner_name"), "?") + ")";
        return join(
                product,
                location,
                condition == null ? null : CONDITIONS.getOrDefault(condition, condition.toString()),
                owner);
    }

    private static String join(String... parts) {
        return Arrays.stream(parts).filter(Objects::nonNull).collect(Collectors.joining(" · "));
    }

    /** 화면에서 열 대상. 원장 쌍은 그 처리, 거래 품목은 그 문서, 재고 키는 제품으로 연다. */
    private static AdminRefs.TargetRef target(ResultSet rs, String type) throws SQLException {
        return switch (type) {
            case "EQUIPMENT" -> ref("EQUIPMENT", rs.getObject("equipment_id", UUID.class));
            case "STOCK_TRANSACTION", "LEDGER_PAIR" ->
                ref("STOCK_TRANSACTION", rs.getObject("transaction_id", UUID.class));
            case "TRADE_LINE", "TRADE_DOCUMENT" -> ref("TRADE_DOCUMENT", rs.getObject("document_id", UUID.class));
            case "STOCK_KEY", "PERIOD_STOCK_KEY", "PRODUCT" -> ref("PRODUCT", rs.getObject("product_id", UUID.class));
            default -> null;
        };
    }

    private static AdminRefs.TargetRef ref(String type, UUID id) {
        return id == null ? null : new AdminRefs.TargetRef(type, id);
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
