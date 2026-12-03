package kr.co.unipoint.asset.project.infrastructure.persistence;

import kr.co.unipoint.asset.project.domain.ProjectCodes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 자문 잠금과 최대값 조회를 따로 실행한다. 같은 문장에서 하면 READ COMMITTED의 문장 스냅샷이 잠금 전에 잡혀, 앞서 끝난 트랜잭션이 넣은 코드를 보지 못한다.
 */
@Component
class JdbcProjectCodes implements ProjectCodes {

    private final JdbcClient jdbc;

    JdbcProjectCodes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String next(int year) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('project.projects.project_code'))")
                .query()
                .singleRow();
        String prefix = "P-" + year + "-";
        int last = jdbc.sql("""
                        SELECT coalesce(max(substring(project_code FROM 8)::int), 0)
                        FROM project.projects
                        WHERE project_code LIKE :prefix || '%'
                        """).param("prefix", prefix).query(Integer.class).single();
        return prefix + String.format("%06d", last + 1);
    }
}
