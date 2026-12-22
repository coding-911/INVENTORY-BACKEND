package kr.co.unipoint.asset.product.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.SortColumns;
import kr.co.unipoint.asset.product.application.BundleFilter;
import kr.co.unipoint.asset.product.application.BundleQueries;
import kr.co.unipoint.asset.product.application.BundleView;
import kr.co.unipoint.asset.product.application.BundleView.Component;
import kr.co.unipoint.asset.product.application.BundleView.ProductRef;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 구성 묶음 화면의 {@code product.bundles}·{@code bundle_components} 읽기 (테이블 정의서 3.5). 묶음은 수십 건 규모라 검색어는 인덱스 없이 훑고,
 * 제품 조건은 {@code ix_bundle_components_product_id}, 한 페이지의 구성품은 {@code ix_bundle_components_bundle_id}로 쿼리 하나에 읽는다.
 * 구성품은 넣은 순서(id, UUID v7)로 준다.
 */
@org.springframework.stereotype.Component
class JdbcBundleQueries implements BundleQueries {

    private static final String SELECT = """
            SELECT b.id, b.bundle_code, b.bundle_name, b.is_active, b.note, b.version
            FROM product.bundles b
            WHERE b.deleted_at IS NULL
            """;

    /** 구성 묶음 목록에서 정렬할 수 있는 항목 (API 목록 "구성 묶음 목록"). */
    static final SortColumns SORT =
            new SortColumns(Map.of("bundleCode", "b.bundle_code", "bundleName", "b.bundle_name"), "b.id");

    private final JdbcClient jdbc;

    JdbcBundleQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<BundleView> findPage(BundleFilter filter, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (filter.keyword() != null) {
            conditions.add("(b.bundle_code ILIKE :pattern ESCAPE '\\' OR b.bundle_name ILIKE :pattern ESCAPE '\\')");
            params.put("pattern", "%" + escapeLike(filter.keyword()) + "%");
        }
        if (filter.productId() != null) {
            conditions.add("EXISTS (SELECT 1 FROM product.bundle_components c"
                    + " WHERE c.bundle_id = b.id AND c.product_id = :productId)");
            params.put("productId", filter.productId());
        }
        if (filter.active() != null) {
            conditions.add("b.is_active = :active");
            params.put("active", filter.active());
        }
        String where = conditions.stream().map(c -> "AND " + c + "\n").reduce("", String::concat);
        long total = jdbc.sql("SELECT count(*) FROM (" + SELECT + where + ") t")
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0) {
            return new PageImpl<>(List.of(), pageable, 0);
        }
        List<BundleView> page = jdbc.sql(
                        SELECT + where + SORT.orderBy(pageable.getSort()) + " LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query(JdbcBundleQueries::bundle)
                .list();
        Map<UUID, List<Component>> components =
                componentsOf(page.stream().map(BundleView::id).toList());
        return new PageImpl<>(
                page.stream()
                        .map(b -> b.withComponents(components.getOrDefault(b.id(), List.of())))
                        .toList(),
                pageable,
                total);
    }

    @Override
    public Optional<BundleView> findById(UUID id) {
        return jdbc.sql(SELECT + "AND b.id = :id")
                .param("id", id)
                .query(JdbcBundleQueries::bundle)
                .optional()
                .map(b -> b.withComponents(componentsOf(List.of(id)).getOrDefault(id, List.of())));
    }

    private Map<UUID, List<Component>> componentsOf(Collection<UUID> bundleIds) {
        // 마지막 쪽보다 뒤의 쪽은 비어 있다. 빈 목록으로는 IN ()을 만들 수 없다.
        if (bundleIds.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .sql("""
                        SELECT c.bundle_id, c.product_id, p.item_code, p.product_name, p.unit, c.quantity_per_set
                        FROM product.bundle_components c
                        JOIN product.products p ON p.id = c.product_id
                        WHERE c.bundle_id IN (:ids)
                        ORDER BY c.bundle_id, c.id
                        """)
                .param("ids", bundleIds)
                .query((rs, n) -> Map.entry(
                        rs.getObject("bundle_id", UUID.class),
                        new Component(
                                new ProductRef(
                                        rs.getObject("product_id", UUID.class),
                                        rs.getString("item_code"),
                                        rs.getString("product_name"),
                                        rs.getString("unit")),
                                rs.getInt("quantity_per_set"))))
                .list()
                .stream()
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static BundleView bundle(ResultSet rs, int n) throws SQLException {
        return new BundleView(
                rs.getObject("id", UUID.class),
                rs.getString("bundle_code"),
                rs.getString("bundle_name"),
                rs.getBoolean("is_active"),
                null,
                rs.getString("note"),
                false,
                rs.getInt("version"));
    }
}
