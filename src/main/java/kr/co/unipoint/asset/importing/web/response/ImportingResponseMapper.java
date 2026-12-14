package kr.co.unipoint.asset.importing.web.response;

import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import kr.co.unipoint.asset.importing.application.AttachmentView;
import org.mapstruct.Mapper;

/** 첨부 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface ImportingResponseMapper {

    AttachmentResponse toResponse(AttachmentView attachment, boolean canOpen);
}
