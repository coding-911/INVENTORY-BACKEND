package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * 구성 묶음의 구성품 한 줄.
 *
 * @param productId 사용 중인 제품. 한 묶음에 한 줄만
 * @param quantityPerSet 1세트에 들어가는 수량, 1 이상
 */
public record BundleComponentRequest(
        @NotNull UUID productId, @NotNull @Positive Integer quantityPerSet) {}
