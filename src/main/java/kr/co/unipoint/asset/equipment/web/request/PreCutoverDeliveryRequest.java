package kr.co.unipoint.asset.equipment.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/** 기준일 이전 납품 장비 등록 요청 (API 목록 "기준일 이전 납품 장비 등록"). */
public record PreCutoverDeliveryRequest(@NotEmpty List<@NotNull @Valid PreCutoverDeliveryItem> items) {

    /**
     * @param serialNo 모르면 비운다(미확인)
     * @param deliveredPartnerId 납품처 고객사
     * @param deliveredDate 기준일보다 앞선 날짜
     * @param salesDocumentId 그 프로젝트의 매출 문서(선택)
     */
    public record PreCutoverDeliveryItem(
            @NotNull UUID productId,
            @Size(max = 100) String serialNo,
            @NotNull UUID deliveredPartnerId,
            @NotNull UUID projectId,
            @NotNull @MinDate LocalDate deliveredDate,
            UUID salesDocumentId,
            String note) {}
}
