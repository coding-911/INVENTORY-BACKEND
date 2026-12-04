package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 발주 외 입고 (API 목록 "발주 없이 입고 (비정상 입고)").
 *
 * @param counterpartyPartnerId 보낸 거래처
 * @param tradeDocumentId 관련 발주(매입·선발주). 없으면 null
 * @param referenceNo 거래명세서 번호 같은 바깥 번호
 * @param reason 사유. 비어 있지 않음
 * @param reviewerId 확인 요청을 받을 승인자
 */
public record UnplannedReceiptCommand(
        LocalDate businessDate,
        UUID counterpartyPartnerId,
        UUID tradeDocumentId,
        String referenceNo,
        UnplannedReason reasonCode,
        String reason,
        String note,
        UUID reviewerId,
        List<Line> lines) {

    public UnplannedReceiptCommand {
        lines = List.copyOf(lines);
    }

    /** @param serialNos 시리얼 제품이면 수량만큼(미확인은 null·빈 값). 아니면 비운다 */
    public record Line(UUID productId, UUID locationId, int quantity, List<String> serialNos) {

        public Line {
            serialNos = serialNos == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(serialNos));
        }
    }
}
