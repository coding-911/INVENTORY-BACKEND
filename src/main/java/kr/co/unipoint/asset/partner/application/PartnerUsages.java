package kr.co.unipoint.asset.partner.application;

import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * {@link PartnerUsage} 구현 전부를 모아 부른다 (docs/dev/directory-structure.md 5절 규칙 7). 구현은 거래처를 가리키는 기록을 가진 모듈이 더한다. 아직
 * 만들지 않은 모듈은 구현이 없어 이력이 없는 것으로 본다.
 */
@Component
class PartnerUsages {

    private final ObjectProvider<PartnerUsage> usages;

    PartnerUsages(ObjectProvider<PartnerUsage> usages) {
        this.usages = usages;
    }

    boolean hasHistory(UUID partnerId) {
        return usages.orderedStream().anyMatch(usage -> usage.hasHistory(partnerId));
    }
}
