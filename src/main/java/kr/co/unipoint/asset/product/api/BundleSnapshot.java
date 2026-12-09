package kr.co.unipoint.asset.product.api;

import java.util.Map;
import java.util.UUID;

/**
 * 묶음 납품이 보는 구성 묶음 값.
 *
 * @param active 사용 중인지
 * @param components 구성품 id → 세트당 수량
 */
public record BundleSnapshot(UUID id, boolean active, Map<UUID, Integer> components) {

    public BundleSnapshot {
        components = Map.copyOf(components);
    }
}
