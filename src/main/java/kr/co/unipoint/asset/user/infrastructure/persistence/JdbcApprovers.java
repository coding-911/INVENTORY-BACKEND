package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.user.api.Approvers;
import kr.co.unipoint.asset.user.application.ApproverQueries;
import kr.co.unipoint.asset.user.application.ApproverView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 지워지지 않은 사용 중인 계정 중 역할에 {@code APPROVE}가 있는 사람. 승인자 확인({@link Approvers})과 목록이 같은 조건을 쓴다. */
@Component
class JdbcApprovers implements Approvers, ApproverQueries {

    private static final String APPROVERS = """
            FROM auth.users u
            JOIN auth.role_permissions rp ON rp.role_id = u.role_id AND rp.permission_code = 'APPROVE'
            WHERE u.deleted_at IS NULL AND u.is_active
            """;

    private final JdbcClient jdbc;

    JdbcApprovers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isApprover(UUID userId) {
        return jdbc.sql("SELECT count(*) " + APPROVERS + "AND u.id = :id")
                        .param("id", userId)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public List<ApproverView> findAll() {
        return jdbc.sql("SELECT u.id, u.name " + APPROVERS + "ORDER BY u.name, u.id")
                .query((rs, rowNum) -> new ApproverView(rs.getObject("id", UUID.class), rs.getString("name")))
                .list();
    }
}
