package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 정산 취소 요청 (처리 묶음이 없는 전환). */
public record SettlementCancelRequest(
        @NotBlank @Size(max = 1000) String reason) {}
