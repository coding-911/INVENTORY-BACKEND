package kr.co.unipoint.asset.product.application;

import java.util.List;
import java.util.UUID;

/**
 * 구성 묶음 만들기·수정 값. 수정에서는 보낸 것만 바꾼다(null은 그대로).
 *
 * @param components 보내면 구성품을 통째로 바꾼다
 */
public record BundleFields(
        String bundleCode, String bundleName, String note, Boolean active, List<Component> components) {

    public BundleFields {
        components = components == null ? null : List.copyOf(components);
    }

    public record Component(UUID productId, int quantityPerSet) {}
}
