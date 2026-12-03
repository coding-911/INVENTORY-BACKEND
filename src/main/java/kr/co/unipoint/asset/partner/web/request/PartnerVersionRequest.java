package kr.co.unipoint.asset.partner.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * 거래처 삭제·담당자 삭제 요청 (API 목록 "거래처 삭제", "담당자 삭제"). 본문이 {@code version}뿐이라 함께 쓴다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 */
public record PartnerVersionRequest(@NotNull Integer version) {}
