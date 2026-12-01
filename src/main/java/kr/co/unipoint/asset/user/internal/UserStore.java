package kr.co.unipoint.asset.user.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.user.internal.LoginService.RoleRef;
import kr.co.unipoint.asset.user.internal.UserService.UserFilter;
import kr.co.unipoint.asset.user.internal.UserService.UserView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 계정 관리 화면의 {@code auth.users} 읽기 (테이블 정의서 3절). 삭제된 계정은 없는 것으로 본다. 로그인용 읽기는 {@link UserAccountStore}.
 *
 * <p>계정은 사내 사용자 수만큼이라 적다. 검색어 조건은 인덱스 없이 훑는다.
 */
@Component
class UserStore {

    /** 기록 시각은 서울 시간으로 보낸다 (API 명세서 1.8). */
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String FROM = """
            FROM auth.users u
            JOIN auth.roles r ON r.id = u.role_id
            WHERE u.deleted_at IS NULL
            """;

    private static final String COLUMNS = """
            SELECT u.id, u.login_id, u.name, u.email, u.is_active, u.must_change_password, u.last_login_at, u.created_at, u.updated_at, u.version,
                   r.id AS role_id, r.code AS role_code, r.name AS role_name
            """;

    /** 사용자 목록에서 정렬할 수 있는 항목 (API 목록 "사용자 목록"). */
    static final SortColumns SORT = new SortColumns(
            Map.of(
                    "loginId", "u.login_id",
                    "name", "u.name",
                    "lastLoginAt", "u.last_login_at",
                    "createdAt", "u.created_at"),
            "u.id");

    private final JdbcClient jdbc;

    UserStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Page<UserView> findPage(UserFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            conditions.add("(u.login_id ILIKE :pattern ESCAPE '\\' OR u.name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
        }
        if (!filter.roleCodes().isEmpty()) {
            conditions.add("r.code IN (:roleCodes)");
            params.put("roleCodes", filter.roleCodes());
        }
        if (filter.active() != null) {
            conditions.add("u.is_active = :active");
            params.put("active", filter.active());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        String orderBy = SORT.orderBy(pageable.getSort());

        long total = jdbc.sql("SELECT count(*) " + FROM + where)
                .params(params)
                .query(Long.class)
                .single();
        List<UserView> items = total == 0
                ? List.of()
                : jdbc.sql(COLUMNS + FROM + where + orderBy + " LIMIT :limit OFFSET :offset")
                        .params(params)
                        .param("limit", pageable.getPageSize())
                        .param("offset", pageable.getOffset())
                        .query(UserStore::user)
                        .list();
        return new PageImpl<>(items, pageable, total);
    }

    Optional<UserView> findById(UUID id) {
        return jdbc.sql(COLUMNS + FROM + "AND u.id = :id")
                .param("id", id)
                .query(UserStore::user)
                .optional();
    }

    /**
     * 이 계정 말고 그 역할의 사용 중인 계정(삭제된 계정 제외)이 있는지. 마지막 관리자 보호(INV-80)에서 관리자 역할 행을 잠근 뒤 부른다. {@code
     * ix_users_role_id}를 쓴다.
     */
    boolean hasOtherActiveUserWithRole(UUID roleId, UUID exceptId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM auth.users
                                       WHERE role_id = :roleId AND is_active AND deleted_at IS NULL AND id <> :id)
                        """)
                .param("roleId", roleId)
                .param("id", exceptId)
                .query(Boolean.class)
                .single();
    }

    /** {@code ILIKE}에서 {@code %}·{@code _}·{@code \}를 글자 그대로 찾게 한다. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static UserView user(ResultSet rs, int rowNum) throws SQLException {
        return new UserView(
                rs.getObject("id", UUID.class),
                rs.getString("login_id"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getBoolean("is_active"),
                rs.getBoolean("must_change_password"),
                new RoleRef(rs.getObject("role_id", UUID.class), rs.getString("role_code"), rs.getString("role_name")),
                seoul(rs.getObject("last_login_at", OffsetDateTime.class)),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
