package kr.co.unipoint.asset.admin.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
                                        SELECT id, check_code, target_type, target_key, detail::text AS detail, first_found_at,
                                               last_found_at, resolved_at
                                        FROM admin.integrity_check_results
                                        """ + where
                                        + " ORDER BY last_found_at DESC, id DESC LIMIT :limit OFFSET :offset"),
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
        String code = rs.getString("check_code");
        return new IntegrityResultView(
                rs.getObject("id", UUID.class),
                code,
                IntegrityCheck.valueOf(code).title(),
                rs.getString("target_type"),
                rs.getString("target_key"),
                json.readValue(rs.getString("detail"), DETAIL),
                seoul(rs.getObject("first_found_at", OffsetDateTime.class)),
                seoul(rs.getObject("last_found_at", OffsetDateTime.class)),
                seoul(rs.getObject("resolved_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
