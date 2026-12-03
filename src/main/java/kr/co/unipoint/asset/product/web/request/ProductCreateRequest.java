package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 제품 등록 요청 (API 목록 "제품 등록"). 선택 항목의 빈 문자열은 값 없음 (API 명세서 1.9).
 *
 * @param itemCode 글자로 받아 앞자리 0을 지킨다. 삭제된 제품과도 겹칠 수 없다
 * @param categoryId 사용 중인 품목군
 * @param unit 없거나 비었으면 EA
 * @param serialManaged 없으면 false. 처음 등록할 때 정한다(A3)
 */
public record ProductCreateRequest(
        @NotBlank @Size(max = 50) String itemCode,
        @NotBlank @Size(max = 200) String productName,
        @NotNull UUID categoryId,
        @Size(max = 100) String modelName,
        @Size(max = 100) String manufacturer,
        @Size(max = 100) String componentRole,
        String specification,
        @Size(max = 20) String unit,
        Boolean serialManaged,
        String note) {}
