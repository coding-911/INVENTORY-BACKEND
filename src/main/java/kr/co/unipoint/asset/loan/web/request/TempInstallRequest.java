package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 빌려 온 장비 임시 설치 요청 (API 목록 "빌려 온 장비 임시 설치").
 *
 * @param siteLocationId 고객사 현장 위치
 */
public record TempInstallRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID projectId,
        @NotNull UUID siteLocationId,
        String note,
        @NotEmpty List<@NotNull @Valid TempInstallLine> lines) {

    /**
     * @param productId 대차 품목의 제품
     * @param fromLocationId 자사 창고 위치
     * @param equipmentIds 시리얼 제품이면 수량만큼, 이 대차로 받은 장비. 아니면 비운다
     */
    public record TempInstallLine(
            @NotNull UUID productId,
            @NotNull UUID fromLocationId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
