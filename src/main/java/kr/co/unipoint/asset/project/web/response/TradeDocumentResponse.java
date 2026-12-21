package kr.co.unipoint.asset.project.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.application.Refs.ProjectRef;
import kr.co.unipoint.asset.project.application.Refs.ReleasedAllocationRef;
import kr.co.unipoint.asset.project.application.Refs.TradeDocumentRef;
import kr.co.unipoint.asset.project.application.Refs.UserRef;
import kr.co.unipoint.asset.project.application.TradeDocumentView.TradeDocumentProgress;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 응답 객체 {@code TradeDocument} (API 명세서 3절). 첨부 수는 5단계에 더한다.
 *
 * @param lines 문서 하나를 돌려주는 응답(상세·등록·수정·확정)에만 넣는다(줄 번호 순). 목록에는 없다
 * @param updatedAt 고친 적이 없으면 null
 * @param copiedFromDocument 매입·선발주를 복사한 매출 문서만(PRJ-04)
 * @param deletedAt 삭제된 문서만
 * @param deletedBy 삭제된 문서만
 * @param progress 품목 수량 합과 처리·마감한 수량 합(목록의 "처리 n/m")
 * @param releasedAllocations 잔량 마감 응답에만: 마감으로 풀린 예정 배정(#88)
 */
public record TradeDocumentResponse(
        UUID id,
        ProjectRef project,
        TradeType tradeType,
        PartnerRef partner,
        String documentNo,
        LocalDate documentDate,
        TradeDocumentStatus status,
        String note,
        @JsonInclude(JsonInclude.Include.NON_NULL) TradeDocumentRef copiedFromDocument,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<TradeLineResponse> lines,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) OffsetDateTime deletedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) UserRef deletedBy,
        int version,
        TradeDocumentProgress progress,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ReleasedAllocationRef> releasedAllocations) {}
