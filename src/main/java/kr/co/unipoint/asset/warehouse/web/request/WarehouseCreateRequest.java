package kr.co.unipoint.asset.warehouse.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 창고 등록 요청 (API 목록 "창고 등록"). 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9).
 *
 * @param warehouseCode 삭제된 창고와도 겹칠 수 없다
 */
public record WarehouseCreateRequest(
        @NotBlank @Size(max = 30) String warehouseCode,
        @NotBlank @Size(max = 100) String warehouseName,
        @Size(max = 300) String address,
        String note) {}
