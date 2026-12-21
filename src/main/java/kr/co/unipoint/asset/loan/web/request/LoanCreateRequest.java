package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;

/**
 * 대차 문서 만들기.
 *
 * @param projectId 관련 프로젝트(참고용). 진행 중인 것만
 * @param dueDate 기한. 없어도 된다
 * @param preCutover 기준일 전부터의 대차. {@code STOCK_ADJUST}가 있어야 한다
 * @param reviewerId 승인자. 대여(기준일 전 대차 제외)는 필수
 */
public record LoanCreateRequest(
        @NotNull LoanDirection direction,
        @NotNull UUID partnerId,
        UUID projectId,
        @NotNull SettlementMethod settlementMethod,
        @MinDate LocalDate dueDate,
        Boolean preCutover,
        String note,
        @NotEmpty List<@Valid @NotNull LoanLineRequest> lines,
        UUID reviewerId) {}
