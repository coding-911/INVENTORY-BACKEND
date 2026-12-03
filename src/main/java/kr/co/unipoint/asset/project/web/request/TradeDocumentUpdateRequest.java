package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 거래 문서 수정 요청 (API 목록 "거래 문서 수정"). 보낸 항목만 바꾼다. 작성 중은 모두, 확정은 메모와 기준일 이전 처리 수량만, 완료는 메모만 고칠 수 있다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param documentNo 빈 문자열이면 비운다
 * @param note 빈 문자열이면 비운다
 * @param lines 보내면 문서 품목 전체다. 목록에 없는 줄은 빼고(처리·변경 이력이 있는 줄은 못 뺀다), id 없는 줄은 더한다. 보내지 않으면 품목은 그대로
 */
public record TradeDocumentUpdateRequest(
        @NotNull Integer version,
        UUID projectId,
        UUID partnerId,
        @Size(max = 50) String documentNo,
        LocalDate documentDate,
        String note,
        List<@Valid @NotNull TradeLineUpdateRequest> lines) {}
