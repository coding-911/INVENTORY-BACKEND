package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import kr.co.unipoint.asset.equipment.domain.WarrantyBasis;

/**
 * 보증 넣기·고치기. 날짜·기준·비고를 보낸 값으로 바꾼다(빈 값은 지운다).
 *
 * @param basis 없으면 납품일({@code DELIVERY})
 * @param reason 이미 넣은 날짜를 바꾸거나 지울 때 필수(#75)
 * @param version 보증이 없던 장비면 null
 */
public record WarrantyUpdate(
        LocalDate startDate, LocalDate endDate, WarrantyBasis basis, String note, String reason, Integer version) {}
