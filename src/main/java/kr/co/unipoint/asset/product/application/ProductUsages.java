package kr.co.unipoint.asset.product.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.api.ProductUsage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * {@link ProductUsage} 구현 전부를 모아 부른다 (docs/dev/directory-structure.md 5절 규칙 7). 구현은 제품을 가리키는 기록을 가진 모듈이 더한다. 아직
 * 만들지 않은 모듈은 구현이 없어 이력·남은 양이 없는 것으로 본다.
 */
@Component
class ProductUsages {

    private final ObjectProvider<ProductUsage> usages;

    ProductUsages(ObjectProvider<ProductUsage> usages) {
        this.usages = usages;
    }

    /** 주어진 제품 중 처리 이력이 있는 것. 목록은 한 번에 묻는다. */
    Set<UUID> withHistory(Collection<UUID> productIds) {
        Set<UUID> result = new HashSet<>();
        if (productIds.isEmpty()) {
            return result;
        }
        usages.orderedStream().forEach(usage -> result.addAll(usage.withHistory(productIds)));
        return result;
    }

    boolean hasHistory(UUID productId) {
        return !withHistory(Set.of(productId)).isEmpty();
    }

    /** 이 품목군들을 범위로 잡은 진행 중·승인 대기 실사의 번호 (INV-48). */
    List<String> countingCategories(Collection<UUID> categoryIds) {
        return usages.orderedStream()
                .flatMap(usage -> usage.countingCategories(categoryIds).stream())
                .distinct()
                .sorted()
                .toList();
    }

    /** 사용 중지를 막는 남은 양의 합 (INV-71). */
    ProductOpenUsage openUsage(UUID productId) {
        return usages.orderedStream()
                .map(usage -> usage.openUsage(productId))
                .reduce(ProductOpenUsage.NONE, ProductOpenUsage::plus);
    }
}
