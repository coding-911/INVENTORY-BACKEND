package kr.co.unipoint.asset.product.domain;

import java.util.UUID;

/**
 * 제품 등록·수정에서 받는 항목 (API 목록 "제품 등록", "제품 수정"). 수정에서는 null이 "바꾸지 않음"이다. 사용 여부는 여기 없다(사용 중지·다시 사용
 * API).
 */
public record ProductFields(
        String itemCode,
        String productName,
        UUID categoryId,
        String modelName,
        String manufacturer,
        String componentRole,
        String specification,
        String unit,
        Boolean serialManaged,
        String note) {}
