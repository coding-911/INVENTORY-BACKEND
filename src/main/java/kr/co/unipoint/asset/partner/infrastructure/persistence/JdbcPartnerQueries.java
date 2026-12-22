package kr.co.unipoint.asset.partner.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.partner.application.ContactView;
import kr.co.unipoint.asset.partner.application.PartnerFilter;
import kr.co.unipoint.asset.partner.application.PartnerQueries;
import kr.co.unipoint.asset.partner.application.PartnerView;
import kr.co.unipoint.asset.partner.domain.PartnerRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 거래처 화면의 {@code partner} 스키마 읽기 (테이블 정의서 3.8). 삭제된 거래처·담당자는 없는 것으로 본다.
 *
 * <p>거래처는 수백 건 규모다. 검색어 조건(부분 일치)은 인덱스 없이 훑고, 구분과 담당자는 {@code ix_partner_roles_partner_id}·{@code
 * ix_contacts_partner_id}로 거래처마다 찾는다.
 */
@Component
class JdbcPartnerQueries implements PartnerQueries {

    /** 기록 시각은 서울 시간으로 보낸다 (API 명세서 1.8). */
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String CONTACT_COLUMNS = "id, name, department, position, phone, email, is_primary, version";

    private static final String FROM = """
            FROM partner.partners p
            LEFT JOIN LATERAL (
                SELECT %s
                FROM partner.contacts c
                WHERE c.partner_id = p.id AND c.is_primary AND c.deleted_at IS NULL
                ORDER BY c.id
                LIMIT 1
            ) pc ON true
            WHERE p.deleted_at IS NULL
            """.formatted(CONTACT_COLUMNS);

    private static final String COLUMNS = """
            SELECT p.id, p.partner_name, p.business_reg_no, p.address, p.phone, p.is_active, p.note,
                   p.created_at, p.updated_at, p.version,
                   ARRAY(SELECT r.role FROM partner.partner_roles r WHERE r.partner_id = p.id ORDER BY r.role) AS roles,
                   pc.id AS pc_id, pc.name AS pc_name, pc.department AS pc_department, pc.position AS pc_position,
                   pc.phone AS pc_phone, pc.email AS pc_email, pc.is_primary AS pc_is_primary, pc.version AS pc_version
            """;

    /** 거래처 목록에서 정렬할 수 있는 항목 (API 목록 "거래처 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "partnerName", "p.partner_name",
                    "businessRegNo", "p.business_reg_no",
                    "createdAt", "p.created_at"),
            "p.id");

    private final JdbcClient jdbc;

    JdbcPartnerQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<PartnerView> findPage(PartnerFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            // 사업자등록번호는 숫자만 저장하므로 검색어의 하이픈을 빼고 맞춘다.
            String digits = filter.keyword().replace("-", "");
            conditions.add(
                    digits.isEmpty()
                            ? "p.partner_name ILIKE :pattern ESCAPE '\\'"
                            : "(p.partner_name ILIKE :pattern ESCAPE '\\' OR p.business_reg_no LIKE :digits ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
            params.put("digits", "%" + escapeLike(digits) + "%");
            params.put("exact", filter.keyword());
            params.put("exactDigits", digits);
        }
        if (!filter.roles().isEmpty()) {
            conditions.add(
                    "EXISTS (SELECT 1 FROM partner.partner_roles r WHERE r.partner_id = p.id AND r.role IN (:roles))");
            params.put("roles", filter.roles().stream().map(PartnerRole::name).toList());
        }
        if (filter.active() != null) {
            conditions.add("p.is_active = :active");
            params.put("active", filter.active());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(
                pageable.getSort(),
                filter.keyword() == null
                        ? null
                        : "(lower(p.partner_name) = lower(:exact) OR p.business_reg_no = :exactDigits)");

        long total = jdbc.sql("SELECT count(*) FROM partner.partners p WHERE p.deleted_at IS NULL\n" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<PartnerView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(JdbcPartnerQueries::partner)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public Optional<PartnerView> findById(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "AND p.id = :id")
                .param("id", id)
                .query(JdbcPartnerQueries::partner)
                .optional();
    }

    @Override
    public List<ContactView> findContacts(UUID partnerId) {
        return jdbc.sql("SELECT " + CONTACT_COLUMNS + " FROM partner.contacts"
                        + " WHERE partner_id = :partnerId AND deleted_at IS NULL ORDER BY is_primary DESC, id")
                .param("partnerId", partnerId)
                .query((rs, rowNum) -> contact(rs, ""))
                .list();
    }

    @Override
    public Optional<ContactView> findContact(UUID contactId) {
        return jdbc.sql("SELECT " + CONTACT_COLUMNS + " FROM partner.contacts WHERE id = :id AND deleted_at IS NULL")
                .param("id", contactId)
                .query((rs, rowNum) -> contact(rs, ""))
                .optional();
    }

    @Override
    public Optional<ExistingPartner> findByBusinessRegNo(String businessRegNo) {
        return jdbc.sql("SELECT id, partner_name FROM partner.partners WHERE business_reg_no = :businessRegNo")
                .param("businessRegNo", businessRegNo)
                .query((rs, rowNum) ->
                        new ExistingPartner(rs.getObject("id", UUID.class), rs.getString("partner_name")))
                .optional();
    }

    @Override
    public Map<UUID, String> namesOf(Collection<UUID> ids) {
        Map<UUID, String> names = new HashMap<>();
        jdbc.sql("SELECT id, partner_name FROM partner.partners WHERE id IN (:ids)")
                .param("ids", ids)
                .query((RowCallbackHandler)
                        rs -> names.put(rs.getObject("id", UUID.class), rs.getString("partner_name")));
        return names;
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static PartnerView partner(ResultSet rs, int rowNum) throws SQLException {
        List<PartnerRole> roles = Arrays.stream((String[]) rs.getArray("roles").getArray())
                .map(PartnerRole::valueOf)
                .toList();
        ContactView primary = rs.getObject("pc_id") == null ? null : contact(rs, "pc_");
        return new PartnerView(
                rs.getObject("id", UUID.class),
                rs.getString("partner_name"),
                rs.getString("business_reg_no"),
                rs.getString("address"),
                rs.getString("phone"),
                roles,
                rs.getBoolean("is_active"),
                rs.getString("note"),
                primary,
                null,
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"),
                null);
    }

    private static ContactView contact(ResultSet rs, String prefix) throws SQLException {
        return new ContactView(
                rs.getObject(prefix + "id", UUID.class),
                rs.getString(prefix + "name"),
                rs.getString(prefix + "department"),
                rs.getString(prefix + "position"),
                rs.getString(prefix + "phone"),
                rs.getString(prefix + "email"),
                rs.getBoolean(prefix + "is_primary"),
                rs.getInt(prefix + "version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
