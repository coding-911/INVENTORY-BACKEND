package kr.co.unipoint.asset.product.web.response;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.product.application.BundleView.Component;

/**
 * 응답 객체 {@code Bundle} (API 명세서 3절).
 *
 * @param components 넣은 순서
 * @param hasHistory 납품에 쓴 적이 있는지. 있으면 삭제 대신 사용 중지한다
 */
public record BundleResponse(
        UUID id,
        String bundleCode,
        String bundleName,
        boolean isActive,
        List<Component> components,
        String note,
        boolean hasHistory,
        int version) {}
