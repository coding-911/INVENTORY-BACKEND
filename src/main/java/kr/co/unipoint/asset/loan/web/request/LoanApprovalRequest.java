package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** 대여 승인 다시 요청. */
public record LoanApprovalRequest(UUID reviewerId, @NotNull Integer version) {}
