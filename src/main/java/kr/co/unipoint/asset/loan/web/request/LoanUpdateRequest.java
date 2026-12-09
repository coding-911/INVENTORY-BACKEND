package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * 대차 문서 수정. 폼 전체를 보낸다: projectId·note를 비우면 지우고, lines에 없는 기존 줄은 뺀다.
 *
 * @param reviewerId 승인이 필요한 대여의 상대 업체·품목을 바꿀 때 필수(승인을 다시 받는다)
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record LoanUpdateRequest(
        @NotNull UUID partnerId,
        UUID projectId,
        String note,
        @NotEmpty List<@Valid @NotNull LoanLineRequest> lines,
        UUID reviewerId,
        @NotNull Integer version) {}
