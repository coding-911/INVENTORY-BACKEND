package kr.co.unipoint.asset.equipment.web.request;

import java.time.LocalDate;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.equipment.domain.WarrantyBasis;

/**
 * 장비 보증 넣기·고치기 요청 (API 목록 "장비 보증 넣기·고치기"). 보낸 값으로 바꾼다(비운 날짜·비고는 지운다).
 *
 * @param startDate 모르면 비운다
 * @param endDate 모르면 비운다. 시작일보다 앞서면 400 {@code WARRANTY_DATE_ORDER}
 * @param basis 시작 기준. 없으면 {@code DELIVERY}(납품일)
 * @param reason 이미 넣은 날짜를 바꾸거나 지울 때 필수(#75). 비어 있던 날짜를 처음 채울 때는 없어도 된다
 * @param version 받은 보증의 version. 보증 기록이 없던 장비면 null
 */
public record WarrantyUpdateRequest(
        @MinDate LocalDate startDate,
        @MinDate LocalDate endDate,
        WarrantyBasis basis,
        String note,
        String reason,
        Integer version) {}
