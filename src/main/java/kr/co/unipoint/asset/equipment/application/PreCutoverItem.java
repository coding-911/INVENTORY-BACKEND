package kr.co.unipoint.asset.equipment.application;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 기준일 이전 납품 장비 하나 (API 목록 "기준일 이전 납품 장비 등록").
 *
 * @param serialNo 모르면 null(미확인)
 * @param deliveredDate 기준일보다 앞선 날짜
 * @param salesDocumentId 연결할 매출 문서. 없으면 null
 */
public record PreCutoverItem(
        UUID productId,
        String serialNo,
        UUID deliveredPartnerId,
        UUID projectId,
        LocalDate deliveredDate,
        UUID salesDocumentId,
        String note) {}
