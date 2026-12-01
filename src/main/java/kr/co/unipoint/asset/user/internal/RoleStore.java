package kr.co.unipoint.asset.user.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.user.internal.RoleService.PermissionView;
import kr.co.unipoint.asset.user.internal.RoleService.RoleView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code auth.roles}·{@code auth.role_permissions}·{@code auth.permissions} 읽기 (테이블 정의서 3.2). 삭제된 역할은 없는 것으로 본다. */
@Component
class RoleStore {

    /** 기록 시각은 서울 시간으로 보낸다 (API 명세서 1절 형식 표: {@code 2026-11-23T11:45:00+09:00}). */
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String ROLE_COLUMNS = """
            SELECT r.id, r.code, r.name, r.description, r.created_at, r.updated_at, r.version,
                   ARRAY(SELECT p.code FROM auth.role_permissions rp JOIN auth.permissions p ON p.code = rp.permission_code
                         WHERE rp.role_id = r.id ORDER BY p.sort_order) AS permissions
            FROM auth.roles r
            WHERE r.deleted_at IS NULL
            """;

    private final JdbcClient jdbc;

    RoleStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 코드 순. 코드는 대문자·숫자·밑줄이라 DB 언어 설정과 상관없이 문자 코드 순({@code COLLATE "C"})으로 고정한다. */
    List<RoleView> findAll() {
        return jdbc.sql(ROLE_COLUMNS + "ORDER BY r.code COLLATE \"C\"")
                .query(RoleStore::role)
                .list();
    }

    Optional<RoleView> findById(UUID id) {
        return jdbc.sql(ROLE_COLUMNS + "AND r.id = :id")
                .param("id", id)
                .query(RoleStore::role)
                .optional();
    }

    /** 그 역할인 계정(삭제된 계정 제외)이 있는지 (R4). {@code ix_users_role_id}를 쓴다. */
    boolean isInUse(UUID roleId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM auth.users WHERE role_id = :roleId AND deleted_at IS NULL)")
                .param("roleId", roleId)
                .query(Boolean.class)
                .single();
    }

    /**
     * 계정에 이 역할을 넣기 전에 역할 행을 잠근다(R4). 역할 삭제는 같은 행을 {@code FOR UPDATE}로 잠그므로, 삭제 중이면 끝날 때까지 기다린 뒤 다시 보고
     * 삭제됐으면 false다. {@code FOR KEY SHARE}라서 역할 이름·권한 수정과는 서로 기다리지 않는다.
     */
    boolean lockForAccount(UUID roleId) {
        return jdbc.sql("SELECT id FROM auth.roles WHERE id = :id AND deleted_at IS NULL FOR KEY SHARE")
                .param("id", roleId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    /** 관리자 역할의 id. 관리자 역할은 고치거나 지울 수 없으므로(R1) 늘 있다. */
    UUID adminRoleId() {
        return jdbc.sql("SELECT id FROM auth.roles WHERE code = :code AND deleted_at IS NULL")
                .param("code", Role.ADMIN)
                .query(UUID.class)
                .single();
    }

    /**
     * 관리자 역할 계정을 줄이기(역할 바꾸기·사용 중지·삭제) 전에 관리자 역할 행을 잠근다(INV-80). 줄이는 요청끼리 차례로 처리되어, 둘이 동시에 "다른 관리자가
     * 있다"고 보고 마지막 두 명을 함께 줄이지 못한다. 관리자 역할로 계정을 만들거나 바꾸는 쪽({@link #lockForAccount})도 이 잠금이 풀릴 때까지 기다린다.
     */
    void lockAdminRole(UUID adminRoleId) {
        jdbc.sql("SELECT id FROM auth.roles WHERE id = :id FOR UPDATE")
                .param("id", adminRoleId)
                .query(UUID.class)
                .single();
    }

    List<PermissionView> findAllPermissions() {
        return jdbc.sql("SELECT code, name, description FROM auth.permissions ORDER BY sort_order")
                .query((rs, rowNum) ->
                        new PermissionView(rs.getString("code"), rs.getString("name"), rs.getString("description")))
                .list();
    }

    private static RoleView role(ResultSet rs, int rowNum) throws SQLException {
        return new RoleView(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("description"),
                List.of((String[]) rs.getArray("permissions").getArray()),
                seoul(rs.getObject("created_at", OffsetDateTime.class)),
                seoul(rs.getObject("updated_at", OffsetDateTime.class)),
                rs.getInt("version"));
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }
}
