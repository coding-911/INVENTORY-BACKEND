package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.user.domain.LoginAccount;
import kr.co.unipoint.asset.user.domain.LoginAccounts;
import kr.co.unipoint.asset.user.domain.RoleRef;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link LoginAccounts}의 JdbcClient 구현. */
@Component
class JdbcLoginAccounts implements LoginAccounts {

    private static final String ACCOUNT_COLUMNS = """
            SELECT u.id, u.login_id, u.name, u.password_hash, u.is_active, u.must_change_password, u.tokens_valid_after,
                   r.id AS role_id, r.code AS role_code, r.name AS role_name,
                   ARRAY(SELECT p.code FROM auth.role_permissions rp JOIN auth.permissions p ON p.code = rp.permission_code
                         WHERE rp.role_id = r.id ORDER BY p.sort_order) AS permissions
            FROM auth.users u
            JOIN auth.roles r ON r.id = u.role_id
            """;

    private final JdbcClient jdbc;

    JdbcLoginAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LoginAccount> findByLoginId(String loginId) {
        return jdbc.sql(ACCOUNT_COLUMNS + "WHERE u.login_id = :loginId AND u.deleted_at IS NULL")
                .param("loginId", loginId)
                .query(JdbcLoginAccounts::account)
                .optional();
    }

    @Override
    public Optional<LoginAccount> findById(UUID id) {
        return jdbc.sql(ACCOUNT_COLUMNS + "WHERE u.id = :id AND u.deleted_at IS NULL")
                .param("id", id)
                .query(JdbcLoginAccounts::account)
                .optional();
    }

    @Override
    public Instant recordLogin(UUID id) {
        return jdbc.sql("UPDATE auth.users SET last_login_at = now() WHERE id = :id RETURNING last_login_at")
                .param("id", id)
                .query((rs, rowNum) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .single();
    }

    @Override
    public boolean changePassword(UUID id, String currentHash, String newHash) {
        return jdbc.sql("""
                        UPDATE auth.users
                        SET password_hash = :newHash, must_change_password = false, tokens_valid_after = now(),
                            updated_at = now(), updated_by = id, version = version + 1
                        WHERE id = :id AND password_hash = :currentHash AND deleted_at IS NULL
                        """)
                        .param("id", id)
                        .param("currentHash", currentHash)
                        .param("newHash", newHash)
                        .update()
                == 1;
    }

    @Override
    public boolean hasActiveAdmin() {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM auth.users u
                            JOIN auth.roles r ON r.id = u.role_id
                            WHERE r.code = 'ADMIN' AND u.is_active AND u.deleted_at IS NULL)
                        """).query(Boolean.class).single();
    }

    @Override
    public boolean loginIdExists(String loginId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM auth.users WHERE login_id = :loginId AND deleted_at IS NULL)")
                .param("loginId", loginId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public UUID createFirstAdmin(String loginId, String name, String passwordHash) {
        return jdbc.sql("""
                        WITH new_user AS (SELECT uuidv7() AS id)
                        INSERT INTO auth.users (id, login_id, name, password_hash, must_change_password, role_id, created_by)
                        SELECT n.id, :loginId, :name, :passwordHash, true, r.id, n.id
                        FROM new_user n JOIN auth.roles r ON r.code = 'ADMIN' AND r.deleted_at IS NULL
                        RETURNING id
                        """)
                .param("loginId", loginId)
                .param("name", name)
                .param("passwordHash", passwordHash)
                .query(UUID.class)
                .single();
    }

    private static LoginAccount account(ResultSet rs, int rowNum) throws SQLException {
        return new LoginAccount(
                rs.getObject("id", UUID.class),
                rs.getString("login_id"),
                rs.getString("name"),
                rs.getString("password_hash"),
                rs.getBoolean("is_active"),
                rs.getBoolean("must_change_password"),
                toInstant(rs.getObject("tokens_valid_after", OffsetDateTime.class)),
                new RoleRef(rs.getObject("role_id", UUID.class), rs.getString("role_code"), rs.getString("role_name")),
                strings(rs.getArray("permissions")));
    }

    private static List<String> strings(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
