package kr.co.unipoint.asset.loan.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 삭제되지 않은 대차 문서의 상대 업체는 이력이 있다(INV-79). {@code ix_loan_documents_partner_id}로 찾는다. */
@Component
class JdbcLoanPartnerUsage implements PartnerUsage {

    private final JdbcClient jdbc;

    JdbcLoanPartnerUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasHistory(UUID partnerId) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM loan.loan_documents WHERE partner_id = :id AND deleted_at IS NULL)")
                .param("id", partnerId)
                .query(Boolean.class)
                .single();
    }
}
