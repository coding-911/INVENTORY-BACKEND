package kr.co.unipoint.asset.delivery.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 현장 직납 요청 (API 목록 "현장 직납 기록").
 *
 * @param deliveryDate 현장 도착일
 */
public record DirectDeliveryCommand(
        UUID salesDocumentId, LocalDate deliveryDate, String place, String note, List<Line> lines) {

    public DirectDeliveryCommand {
        lines = List.copyOf(lines);
    }

    /**
     * @param purchaseLineId 공급사 발주 품목(매입·선발주, 직납). 차입 직납이면 null
     * @param loanLineId 차입 직납이면 대차 품목, 아니면 null
     * @param quantity 현장에서 실제로 받은 수량
     * @param serialNos 시리얼 제품이면 수량만큼(미확인은 null). 아니면 비운다
     */
    public record Line(UUID salesLineId, UUID purchaseLineId, UUID loanLineId, int quantity, List<String> serialNos) {}
}
