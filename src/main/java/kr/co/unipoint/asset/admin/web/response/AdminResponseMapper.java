package kr.co.unipoint.asset.admin.web.response;

import kr.co.unipoint.asset.admin.application.ChangeHistoryView;
import kr.co.unipoint.asset.admin.application.IntegrityResultView;
import kr.co.unipoint.asset.admin.application.NotificationView;
import kr.co.unipoint.asset.admin.application.ReviewView;
import kr.co.unipoint.asset.common.api.CommonMapperConfig;
import org.mapstruct.Mapper;

/** 대기함·알림·정합성 점검·변경 이력 조회 결과 → 응답 (docs/dev/conventions.md 3절). */
@Mapper(config = CommonMapperConfig.class)
public interface AdminResponseMapper {

    ReviewRequestResponse toResponse(ReviewView review);

    NotificationResponse toResponse(NotificationView notification);

    IntegrityResultResponse toResponse(IntegrityResultView result);

    ChangeHistoryResponse toResponse(ChangeHistoryView history);
}
