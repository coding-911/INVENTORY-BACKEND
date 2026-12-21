package kr.co.unipoint.asset.equipment.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 현장 수리 기록 요청 (API 목록 "현장 수리 기록").
 *
 * @param businessDate 고친 날
 * @param note 고친 내용
 */
public record FieldRepairRequest(
        @NotNull @MinDate LocalDate businessDate, @NotBlank String note) {}
