package kr.co.unipoint.asset.allocation.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 배정 수량·비고 바꾸기 요청. 보낸 항목만 바꾼다.
 *
 * @param quantity 새 배정 수량. 소진 수량보다 적을 수 없다(INV-37)
 * @param note 빈 문자열이면 비운다
 * @param reason 수량을 바꾸면 이력에 남는다
 * @param version 배정의 값 (API 명세서 1.6)
 */
public record AllocationChangeRequest(
        @Positive Integer quantity,
        String note,
        String reason,
        @NotNull Integer version) {}
