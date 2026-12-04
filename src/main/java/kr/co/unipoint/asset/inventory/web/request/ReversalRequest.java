package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * 처리 취소 요청 (API 목록 "처리 취소"). 취소 날짜는 받지 않는다: 원래 처리와 같은 업무 날짜로 기록한다(INV-11).
 *
 * @param lineIds 취소할 원장 줄. 비우면 아직 취소하지 않은 줄 전체. 짝(이동·검수 판정)은 하나만 골라도 함께 취소한다
 */
public record ReversalRequest(@NotBlank String reason, List<@NotNull UUID> lineIds) {}
