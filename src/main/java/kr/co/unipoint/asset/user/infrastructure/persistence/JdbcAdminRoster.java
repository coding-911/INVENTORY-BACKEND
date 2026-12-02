package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.AdminRoster;
import kr.co.unipoint.asset.user.domain.Role;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link AdminRoster}의 JdbcClient 구현. */
@Component
class JdbcAdminRoster implements AdminRoster {

    private final JdbcClient jdbc;

    JdbcAdminRoster(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UUID adminRoleId() {
        return jdbc.sql("SELECT id FROM auth.roles WHERE code = :code AND deleted_at IS NULL")
                .param("code", Role.ADMIN)
                .query(UUID.class)
                .single();
    }

    @Override
    public void lockAdminRole(UUID adminRoleId) {
        jdbc.sql("SELECT id FROM auth.roles WHERE id = :id FOR UPDATE")
                .param("id", adminRoleId)
                .query(UUID.class)
                .single();
    }

    /** {@code ix_users_role_id}를 쓴다. */
    @Override
    public boolean hasOtherActiveUserWithRole(UUID roleId, UUID exceptId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM auth.users
                                       WHERE role_id = :roleId AND is_active AND deleted_at IS NULL AND id <> :id)
                        """)
                .param("roleId", roleId)
                .param("id", exceptId)
                .query(Boolean.class)
                .single();
    }
}
