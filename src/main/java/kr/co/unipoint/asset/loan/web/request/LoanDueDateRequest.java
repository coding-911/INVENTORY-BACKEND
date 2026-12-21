package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 대차 기한 바꾸기 (#72).
 *
 * @param reviewerId 확인할 사람({@code APPROVE}). 확인 전인 요청이 이미 있으면 그 요청을 그대로 둔다
 */
public record LoanDueDateRequest(
        @NotNull @MinDate LocalDate dueDate,
        @NotBlank String reason,
        UUID reviewerId,
        @NotNull Integer version) {}
