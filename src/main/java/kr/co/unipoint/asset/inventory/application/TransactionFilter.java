package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.TransactionType;

/**
 * 처리 묶음 목록 검색 조건 (API 목록 "처리 묶음 목록"). 제품·위치·장비 조건은 그 줄이 하나라도 있는 묶음이다.
 *
 * @param transactionNo 처리 번호에 들어 있는 글자
 * @param sourceId 이 업무 기록(거래 문서·대차 문서 등)이 만든 묶음
 */
public record TransactionFilter(
        List<TransactionType> types,
        LocalDate businessDateFrom,
        LocalDate businessDateTo,
        UUID productId,
        UUID locationId,
        UUID equipmentId,
        UUID createdBy,
        String transactionNo,
        UUID sourceId) {

    public TransactionFilter {
        types = types == null ? List.of() : List.copyOf(types);
        transactionNo = transactionNo == null || transactionNo.isBlank() ? null : transactionNo.strip();
    }
}
