package kr.co.unipoint.asset.warehouse.application;

import java.util.UUID;
import kr.co.unipoint.asset.partner.api.PartnerUsage;
import kr.co.unipoint.asset.warehouse.domain.LocationRepository;
import org.springframework.stereotype.Component;

/** 외부 위치가 상대 업체로 가리키는 거래처는 이력이 있는 것으로 본다(거래처 삭제를 막는다). 삭제된 위치는 세지 않는다. */
@Component
class LocationPartnerUsage implements PartnerUsage {

    private final LocationRepository locations;

    LocationPartnerUsage(LocationRepository locations) {
        this.locations = locations;
    }

    @Override
    public boolean hasHistory(UUID partnerId) {
        return locations.existsByPartner(partnerId);
    }
}
