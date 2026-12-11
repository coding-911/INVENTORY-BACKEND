package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.user.api.Approvers;
import kr.co.unipoint.asset.user.api.Auditors;
import kr.co.unipoint.asset.user.api.StockOperators;
import kr.co.unipoint.asset.user.application.UserOption;
import kr.co.unipoint.asset.user.application.UserOptionQueries;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 지워지지 않은 사용 중인 계정 중 역할에 어떤 권한이 있는 사람. 확인({@link Approvers}, {@link StockOperators}), 고르기 목록, 알림 받을 사람({@link
 * Auditors}, 보증 만료 알림의 {@link StockOperators})이 같은 조건을 쓴다.
 */
@Component
class JdbcPermissionHolders implements Approvers, StockOperators, Auditors, UserOptionQueries {

    private static final String HOLDERS = """
            FROM auth.users u
            JOIN auth.role_permissions rp ON rp.role_id = u.role_id AND rp.permission_code = :permission
            WHERE u.deleted_at IS NULL AND u.is_active
            """;

    private final JdbcClient jdbc;

    JdbcPermissionHolders(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isApprover(UUID userId) {
        return holds("APPROVE", userId);
    }

    @Override
    public boolean isStockOperator(UUID userId) {
        return holds("STOCK_OPERATE", userId);
    }

    @Override
    public List<UserOption> approvers() {
        return holders("APPROVE");
    }

    @Override
    public List<UserOption> stockOperators() {
        return holders("STOCK_OPERATE");
    }

    @Override
    public List<UUID> auditorIds() {
        return holderIds("AUDIT_VIEW");
    }

    @Override
    public List<UUID> stockOperatorIds() {
        return holderIds("STOCK_OPERATE");
    }

    private List<UUID> holderIds(String permission) {
        return jdbc.sql("SELECT u.id " + HOLDERS + "ORDER BY u.id")
                .param("permission", permission)
                .query(UUID.class)
                .list();
    }

    private boolean holds(String permission, UUID userId) {
        return jdbc.sql("SELECT count(*) " + HOLDERS + "AND u.id = :id")
                        .param("permission", permission)
                        .param("id", userId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    private List<UserOption> holders(String permission) {
        return jdbc.sql("SELECT u.id, u.name " + HOLDERS + "ORDER BY u.name, u.id")
                .param("permission", permission)
                .query((rs, rowNum) -> new UserOption(rs.getObject("id", UUID.class), rs.getString("name")))
                .list();
    }
}
