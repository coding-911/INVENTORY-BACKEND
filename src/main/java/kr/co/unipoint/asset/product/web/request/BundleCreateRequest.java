package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 구성 묶음 만들기 요청 (API 목록 "구성 묶음 만들기").
 *
 * @param bundleCode 최대 30자. 삭제된 묶음과도 겹칠 수 없다
 * @param bundleName 최대 200자
 * @param components 구성품. 구성비가 정해지기 전이면 비워 둘 수 있다
 */
public record BundleCreateRequest(
        @NotBlank @Size(max = 30) String bundleCode,
        @NotBlank @Size(max = 200) String bundleName,
        String note,
        @NotNull List<@NotNull @Valid BundleComponentRequest> components) {}
