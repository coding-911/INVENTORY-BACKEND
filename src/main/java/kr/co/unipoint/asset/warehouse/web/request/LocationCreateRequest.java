package kr.co.unipoint.asset.warehouse.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.LocationType;

/**
 * 위치 등록 요청 (API 목록 "위치 등록"). 선택 항목의 빈 문자열은 값 없음(API 명세서 1.9).
 *
 * @param locationCode 삭제된 위치와도 겹칠 수 없다
 * @param locationType 없으면 INTERNAL
 * @param warehouseId INTERNAL이면 필수(사용 중인 창고). 외부 위치면 넣지 않는다
 * @param partnerId 외부 위치(수리처·대여처·고객사 현장)면 필수(사용 중인 거래처). INTERNAL이면 넣지 않는다
 */
public record LocationCreateRequest(
        @NotBlank @Size(max = 30) String locationCode,
        @NotBlank @Size(max = 100) String locationName,
        LocationType locationType,
        UUID warehouseId,
        UUID partnerId,
        @Size(max = 30) String zone,
        @Size(max = 30) String rack,
        @Size(max = 30) String shelf,
        String note) {}
