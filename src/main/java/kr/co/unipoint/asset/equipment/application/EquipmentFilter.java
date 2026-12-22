package kr.co.unipoint.asset.equipment.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.equipment.domain.OriginType;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;

/**
 * 장비 목록 검색 조건 (API 목록 "장비 목록 (시리얼 찾기)"). 주지 않은 조건은 보지 않는다.
 *
 * @param serialNo 시리얼에 들어 있는 글자(대소문자 무시). 3자 이상이어야 시리얼 인덱스(pg_trgm)를 타므로 1~2자면 400 {@code
 *     VALIDATION_FAILED}({@code code}={@code SIZE})
 * @param statuses 하나라도 맞으면
 * @param locationId 현재 위치
 * @param loanLineIds 이 대차 품목들로 들어온 장비(받기·대여 출고·초기 재고 연결의 살아 있는 줄). 하나라도 맞으면
 * @param exchangeDocumentId 교환 요청으로 이 매입 문서에 반품했고 아직 대체 장비가 없는 장비(EQ11 발주 입고의 대신 받는 장비)
 */
public record EquipmentFilter(
        String serialNo,
        UUID productId,
        List<EquipmentStatus> statuses,
        SerialStatus serialStatus,
        UUID locationId,
        UUID projectId,
        UUID deliveredPartnerId,
        OriginType originType,
        List<UUID> loanLineIds,
        UUID exchangeDocumentId) {

    /** 시리얼 검색어 최소 길이. pg_trgm은 3글자 조각으로 찾으므로 더 짧으면 인덱스를 못 탄다. */
    public static final int MIN_SERIAL_LENGTH = 3;

    public EquipmentFilter {
        serialNo = serialNo == null || serialNo.isBlank() ? null : serialNo.strip();
        if (serialNo != null && serialNo.codePointCount(0, serialNo.length()) < MIN_SERIAL_LENGTH) {
            throw BusinessException.invalidField("serialNo", "SIZE", "시리얼은 3자 이상 넣어 주세요");
        }
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        loanLineIds = loanLineIds == null ? List.of() : List.copyOf(loanLineIds);
    }
}
