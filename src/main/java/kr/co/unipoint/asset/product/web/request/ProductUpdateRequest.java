package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 제품 수정 요청 (API 목록 "제품 수정"). 바꿀 항목만 보낸다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). 사용 여부는 사용 중지·다시
 * 사용 API로 바꾼다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param reason 이력 있는 제품의 Item Code·단위를 바꿀 때 필수. 제품 변경 이력에 남는다
 * @param serialManaged 이력 있는 제품은 바꿀 수 없다({@code PRODUCT_SERIAL_LOCKED}, A3)
 */
public record ProductUpdateRequest(
        @NotNull Integer version,
        String reason,

        @Size(max = 50) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String itemCode,

        @Size(max = 200) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String productName,

        UUID categoryId,
        @Size(max = 100) String modelName,
        @Size(max = 100) String manufacturer,
        @Size(max = 100) String componentRole,
        String specification,

        @Size(max = 20) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String unit,

        Boolean serialManaged,
        String note) {}
