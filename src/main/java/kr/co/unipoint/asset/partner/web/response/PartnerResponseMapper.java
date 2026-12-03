package kr.co.unipoint.asset.partner.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.partner.application.ContactView;
import kr.co.unipoint.asset.partner.application.PartnerView;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 거래처 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface PartnerResponseMapper {

    @Mapping(target = "isActive", source = "active")
    PartnerResponse toResponse(PartnerView partner);

    @Mapping(target = "isPrimary", source = "primary")
    ContactResponse toResponse(ContactView contact);
}
