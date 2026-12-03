package kr.co.unipoint.asset.warehouse.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.api.LocationUsage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * {@link LocationUsage} 구현 전부를 모아 부른다 (docs/dev/directory-structure.md 5절 규칙 7). 구현은 위치를 가리키는 기록을 가진 모듈이 더한다. 아직
 * 만들지 않은 모듈은 구현이 없어 이력이 없는 것으로 본다.
 */
@Component
class LocationUsages {

    private final ObjectProvider<LocationUsage> usages;

    LocationUsages(ObjectProvider<LocationUsage> usages) {
        this.usages = usages;
    }

    /** 주어진 위치 중 이력이 있는 것. 목록은 한 번에 묻는다. */
    Set<UUID> withHistory(Collection<UUID> locationIds) {
        Set<UUID> result = new HashSet<>();
        if (locationIds.isEmpty()) {
            return result;
        }
        usages.orderedStream().forEach(usage -> result.addAll(usage.withHistory(locationIds)));
        return result;
    }

    boolean hasHistory(UUID locationId) {
        return !withHistory(Set.of(locationId)).isEmpty();
    }
}
