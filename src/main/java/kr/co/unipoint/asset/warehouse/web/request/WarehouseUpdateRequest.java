package kr.co.unipoint.asset.warehouse.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 창고 수정 요청 (API 목록 "창고 수정"). 바꿀 항목만 보낸다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9).
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param isActive false면 그 창고에 새 위치를 만들 수 없다. 이미 있는 위치와 재고는 그대로다
 */
public record WarehouseUpdateRequest(
        @NotNull Integer version,

        @Size(max = 30) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String warehouseCode,

        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String warehouseName,

        @Size(max = 300) String address,
        Boolean isActive,
        String note) {}
