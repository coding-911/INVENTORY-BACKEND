package kr.co.unipoint.asset.partner;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 거래처 API 테스트용 데이터. 테스트끼리 DB를 함께 쓰므로 이름·번호는 매번 새로 만든다. */
final class PartnerFixtures {

    private final JdbcClient jdbc;

    PartnerFixtures(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    static String newTag(String prefix) {
        return prefix
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    /** 숫자 10자리 사업자등록번호(저장 형식). */
    static String newBizNo() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(10_000_000_000L));
    }

    /** 화면에 보이는 형식 {@code 123-45-67890}. */
    static String hyphenated(String bizNo) {
        return bizNo.substring(0, 3) + "-" + bizNo.substring(3, 5) + "-" + bizNo.substring(5);
    }

    UUID partner(String name, String businessRegNo, String... roles) {
        UUID id = jdbc.sql("""
                        INSERT INTO partner.partners (partner_name, business_reg_no, created_by)
                        VALUES (:name, :no, uuidv7()) RETURNING id
                        """)
                .param("name", name)
                .param("no", businessRegNo)
                .query(UUID.class)
                .single();
        for (String role : roles) {
            jdbc.sql("INSERT INTO partner.partner_roles (partner_id, role) VALUES (:id, :role)")
                    .param("id", id)
                    .param("role", role)
                    .update();
        }
        return id;
    }

    UUID contact(UUID partnerId, String name, boolean primary) {
        return jdbc.sql("""
                        INSERT INTO partner.contacts (partner_id, name, is_primary, created_by)
                        VALUES (:partnerId, :name, :primary, uuidv7()) RETURNING id
                        """)
                .param("partnerId", partnerId)
                .param("name", name)
                .param("primary", primary)
                .query(UUID.class)
                .single();
    }

    void set(String table, UUID id, String assignment) {
        jdbc.sql("UPDATE partner." + table + " SET " + assignment + " WHERE id = :id")
                .param("id", id)
                .update();
    }

    long primaryCount(UUID partnerId) {
        return jdbc.sql("""
                        SELECT count(*) FROM partner.contacts
                        WHERE partner_id = :id AND is_primary AND deleted_at IS NULL
                        """).param("id", partnerId).query(Long.class).single();
    }
}
