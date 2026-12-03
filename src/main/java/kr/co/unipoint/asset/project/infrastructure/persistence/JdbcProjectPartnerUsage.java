package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 프로젝트의 고객사(삭제된 프로젝트 포함)나 삭제되지 않은 거래 문서의 거래처로 가리킨 거래처는 이력이 있다(INV-79). */
@Component
class JdbcProjectPartnerUsage implements PartnerUsage {

    private final JdbcClient jdbc;

    JdbcProjectPartnerUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasHistory(UUID partnerId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM project.projects WHERE customer_partner_id = :id)
                            OR EXISTS (SELECT 1 FROM project.trade_documents WHERE partner_id = :id AND deleted_at IS NULL)
                        """).param("id", partnerId).query(Boolean.class).single();
    }
}
