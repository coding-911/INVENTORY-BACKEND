package kr.co.unipoint.asset.equipment.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 장비 시리얼·메모 수정 요청 (API 목록 "장비 시리얼·메모 수정"). 상태·위치는 여기서 바꿀 수 없다.
 *
 * @param serialNo 바꿀 때만 보낸다
 * @param note 바꿀 때만 보낸다. 빈 문자열이면 지운다
 * @param reason 확인된 시리얼을 바꿀 때 필수
 * @param reviewerId 확인된 시리얼을 바꿀 때 필수. 사후 확인 요청을 받을 승인자({@code APPROVE} 권한이 있는 사용 중인 계정)
 */
public record EquipmentUpdateRequest(
        @Size(max = 100) String serialNo,
        String note,
        String reason,
        UUID reviewerId,
        @NotNull Integer version) {}
