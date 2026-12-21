package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 거래 문서 수정 요청 (API 목록 "거래 문서 수정"). 보낸 항목만 바꾼다. 작성 중은 모두, 확정은 재고 원장 처리 규칙 11.2 안에서, 완료는 메모만 고칠 수
 * 있다. 작성 중이 아닌 문서의 수정은 변경 이력에 남는다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param documentNo 빈 문자열이면 비운다
 * @param note 빈 문자열이면 비운다
 * @param lines 보내면 문서 품목 전체다. 목록에 없는 줄은 빼고(처리된 수량이 있는 줄은 못 뺀다), id 없는 줄은 더한다. 보내지 않으면 품목은 그대로
 */
public record TradeDocumentUpdateRequest(
        @NotNull Integer version,
        UUID projectId,
        UUID partnerId,
        @Size(max = 50) String documentNo,
        @MinDate LocalDate documentDate,
        String note,
        List<@Valid @NotNull TradeLineUpdateRequest> lines) {}
