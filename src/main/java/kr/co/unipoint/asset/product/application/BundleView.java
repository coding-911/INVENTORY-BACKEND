package kr.co.unipoint.asset.product.application;

import java.util.List;
import java.util.UUID;

/**
 * 구성 묶음 한 건 (응답 객체 {@code Bundle}, API 명세서 3절).
 *
 * @param components 구성품. 조회 구현이 채운다
 * @param hasHistory 납품에 쓴 적이 있는지. 조회 구현은 false로 채우고 서비스가 {@link #withHasHistory}로 채운다
 */
public record BundleView(
        UUID id,
        String bundleCode,
        String bundleName,
        boolean active,
        List<Component> components,
        String note,
        boolean hasHistory,
        int version) {

    public BundleView withComponents(List<Component> value) {
        return new BundleView(id, bundleCode, bundleName, active, value, note, hasHistory, version);
    }

    public BundleView withHasHistory(boolean value) {
        return new BundleView(id, bundleCode, bundleName, active, components, note, value, version);
    }

    public record Component(ProductRef product, int quantityPerSet) {}

    /** @param unit 제품 단위(예: EA) */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}
}
