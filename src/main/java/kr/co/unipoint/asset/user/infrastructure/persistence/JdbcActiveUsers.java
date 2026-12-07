package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.api.ActiveUsers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@link ActiveUsers} 구현. */
@Component
class JdbcActiveUsers implements ActiveUsers {

    private final JdbcClient jdbc;

    JdbcActiveUsers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isActive(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM auth.users WHERE id = :id AND deleted_at IS NULL AND is_active")
                        .param("id", userId)
                        .query(Long.class)
                        .single()
                > 0;
    }
}
