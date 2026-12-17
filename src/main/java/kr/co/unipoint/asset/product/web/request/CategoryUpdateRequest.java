package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kr.co.unipoint.asset.product.domain.Category;

/**
 * 품목군 수정 요청 (API 목록 "품목군 수정"). 바꿀 항목만 보낸다. 기준 정보라 {@code version}을 받지 않는다 (API 명세서 1.9).
 *
 * @param code 보내면 비어 있으면 안 되고 30자까지. 삭제된 품목군과도 겹칠 수 없다
 * @param name 보내면 비어 있으면 안 되고 100자까지
 * @param sortOrder 0~9999
 * @param isActive 사용 중지해도 이미 그 품목군인 제품은 그대로다
 */
public record CategoryUpdateRequest(
        @Size(max = 30) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String code,

        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String name,

        @Min(value = 0, message = "0 이상이어야 합니다") @Max(value = Category.MAX_SORT_ORDER, message = "9999까지 넣을 수 있습니다")
        Integer sortOrder,

        Boolean isActive) {}
