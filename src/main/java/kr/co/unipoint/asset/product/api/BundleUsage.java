package kr.co.unipoint.asset.product.api;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * 구성 묶음을 가리키는 기록이 있는지 묻는다 (docs/dev/directory-structure.md 5절 규칙 7). 묶음을 쓴 납품 회차를 가진 delivery가 구현한다. 이력이 있는
 * 묶음은 삭제하지 않고 사용 중지한다.
 */
public interface BundleUsage {

    /** 주어진 묶음 중 납품에 쓴 적이 있는 것(취소된 회차 포함). */
    Set<UUID> withHistory(Collection<UUID> bundleIds);
}
