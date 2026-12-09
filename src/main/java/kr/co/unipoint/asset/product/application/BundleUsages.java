package kr.co.unipoint.asset.product.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.BundleUsage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** {@link BundleUsage} 구현 전부를 모아 부른다 (docs/dev/directory-structure.md 5절 규칙 7). 구현이 없으면 이력이 없는 것으로 본다. */
@Component
class BundleUsages {

    private final ObjectProvider<BundleUsage> usages;

    BundleUsages(ObjectProvider<BundleUsage> usages) {
        this.usages = usages;
    }

    Set<UUID> withHistory(Collection<UUID> bundleIds) {
        Set<UUID> result = new HashSet<>();
        if (!bundleIds.isEmpty()) {
            usages.orderedStream().forEach(usage -> result.addAll(usage.withHistory(bundleIds)));
        }
        return result;
    }

    boolean hasHistory(UUID bundleId) {
        return !withHistory(Set.of(bundleId)).isEmpty();
    }
}
