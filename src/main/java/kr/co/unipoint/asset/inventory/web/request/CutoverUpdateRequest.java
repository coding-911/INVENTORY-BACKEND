package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 기준일 정하기 요청 (API 목록 "기준일 정하기").
 *
 * @param cutoverDate 초기 재고를 넣을 날짜. 미래 날짜도 된다
 */
public record CutoverUpdateRequest(
        @NotNull @MinDate LocalDate cutoverDate, @NotNull Integer version) {}
