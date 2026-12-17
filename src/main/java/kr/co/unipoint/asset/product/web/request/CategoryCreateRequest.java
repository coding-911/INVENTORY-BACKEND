package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import kr.co.unipoint.asset.product.domain.Category;

/**
 * 품목군 추가 요청 (API 목록 "품목군 추가").
 *
 * @param code 최대 30자. 삭제된 품목군과도 겹칠 수 없다
 * @param name 최대 100자
 * @param sortOrder 0~9999. 없으면 맨 뒤
 */
public record CategoryCreateRequest(
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 100) String name,

        @Min(value = 0, message = "0 이상이어야 합니다") @Max(value = Category.MAX_SORT_ORDER, message = "9999까지 넣을 수 있습니다")
        Integer sortOrder) {}
