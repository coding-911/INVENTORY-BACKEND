package kr.co.unipoint.asset.warehouse.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import kr.co.unipoint.asset.warehouse.domain.LocationType;

/**
 * 위치 수정 요청 (API 목록 "위치 수정"). 바꿀 항목만 보낸다. 선택 항목은 빈 문자열이면 비운다(API 명세서 1.9). 이력이 있는 위치는 유형·창고·상대 업체를
 * 바꿀 수 없다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param locationType 바꾸면 새 유형에 맞지 않는 쪽(자사 창고로 바꾸면 상대 업체, 외부로 바꾸면 창고)은 비워진다
 * @param isActive 재고가 남아 있어도 사용 중지할 수 있다. 사용 중지한 위치는 새 처리의 도착지로 고를 수 없다
 */
public record LocationUpdateRequest(
        @NotNull Integer version,

        @Size(max = 30) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String locationCode,

        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String locationName,

        LocationType locationType,
        UUID warehouseId,
        UUID partnerId,
        @Size(max = 30) String zone,
        @Size(max = 30) String rack,
        @Size(max = 30) String shelf,
        Boolean isActive,
        String note) {}
