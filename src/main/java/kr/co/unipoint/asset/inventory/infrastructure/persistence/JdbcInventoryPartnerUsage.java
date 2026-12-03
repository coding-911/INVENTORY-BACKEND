package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 원장의 소유 업체나 처리 묶음의 상대 거래처로 가리킨 거래처는 이력이 있다. */
@Component
class JdbcInventoryPartnerUsage implements PartnerUsage {

    private final JdbcClient jdbc;

    JdbcInventoryPartnerUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasHistory(UUID partnerId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM inventory.ledger_entries WHERE owner_partner_id = :id)
                            OR EXISTS (SELECT 1 FROM inventory.stock_transactions WHERE counterparty_partner_id = :id)
                        """).param("id", partnerId).query(Boolean.class).single();
    }
}
