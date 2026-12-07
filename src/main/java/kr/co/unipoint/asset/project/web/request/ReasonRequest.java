package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 거래 문서 취소·품목 잔량 마감 요청.
 *
 * @param reason 변경 이력에 남는다
 * @param version 문서의 값 (API 명세서 1.6)
 */
public record ReasonRequest(
        @NotBlank String reason, @NotNull Integer version) {}
