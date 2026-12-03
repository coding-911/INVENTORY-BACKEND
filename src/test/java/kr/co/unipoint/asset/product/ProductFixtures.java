package kr.co.unipoint.asset.product;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 제품 API 테스트용 데이터. 테스트끼리 DB를 함께 쓰므로 코드는 매번 새로 만든다. */
final class ProductFixtures {

    private final JdbcClient jdbc;

    ProductFixtures(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    static String newCode(String prefix) {
        return prefix
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    UUID category(boolean active) {
        return jdbc.sql("""
                        INSERT INTO product.product_categories (code, name, sort_order, is_active)
                        VALUES (:code, :code, 90, :active) RETURNING id
                        """)
                .param("code", newCode("PC_"))
                .param("active", active)
                .query(UUID.class)
                .single();
    }

    UUID product(String itemCode, String productName, String modelName, UUID categoryId) {
        return jdbc.sql("""
                        INSERT INTO product.products (item_code, product_name, model_name, category_id, created_by)
                        VALUES (:itemCode, :productName, :modelName, :categoryId, uuidv7()) RETURNING id
                        """)
                .param("itemCode", itemCode)
                .param("productName", productName)
                .param("modelName", modelName)
                .param("categoryId", categoryId)
                .query(UUID.class)
                .single();
    }

    void set(UUID productId, String assignment) {
        jdbc.sql("UPDATE product.products SET " + assignment + " WHERE id = :id")
                .param("id", productId)
                .update();
    }

    /** 구성 묶음에 넣어 처리 이력이 있는 제품으로 만든다. */
    void giveHistory(UUID productId) {
        bundle(productId);
    }

    /** 제품을 넣은 구성 묶음을 만들고 그 id를 준다. */
    UUID bundle(UUID productId) {
        UUID bundleId =
                jdbc.sql("""
                        INSERT INTO product.bundles (bundle_code, bundle_name, created_by)
                        VALUES (:code, '시험 묶음', uuidv7()) RETURNING id
                        """).param("code", newCode("B_")).query(UUID.class).single();
        jdbc.sql("""
                        INSERT INTO product.bundle_components (bundle_id, product_id, quantity_per_set)
                        VALUES (:bundleId, :productId, 1)
                        """).param("bundleId", bundleId).param("productId", productId).update();
        return bundleId;
    }

    int version(UUID productId) {
        return jdbc.sql("SELECT version FROM product.products WHERE id = :id")
                .param("id", productId)
                .query(Integer.class)
                .single();
    }
}
