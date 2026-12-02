package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.RoleAssignments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link RoleAssignments}의 JdbcClient 구현. */
@Component
class JdbcRoleAssignments implements RoleAssignments {

    private final JdbcClient jdbc;

    JdbcRoleAssignments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** {@code ix_users_role_id}를 쓴다. */
    @Override
    public boolean isInUse(UUID roleId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM auth.users WHERE role_id = :roleId AND deleted_at IS NULL)")
                .param("roleId", roleId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean lockForAccount(UUID roleId) {
        return jdbc.sql("SELECT id FROM auth.roles WHERE id = :id AND deleted_at IS NULL FOR KEY SHARE")
                .param("id", roleId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }
}
