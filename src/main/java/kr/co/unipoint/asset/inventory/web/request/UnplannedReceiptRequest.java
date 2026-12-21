package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.application.UnplannedReason;

/**
 * 발주 없이 입고 요청 (API 목록 "발주 없이 입고 (비정상 입고)"). 상태는 항상 검수 대기다.
 *
 * @param counterpartyPartnerId 보낸 거래처
 * @param tradeDocumentId 관련 발주(매입·선발주, 선택). 참조만 남기고 발주 잔량은 바꾸지 않는다
 * @param referenceNo 거래명세서 번호 같은 바깥 번호
 * @param reason 사유(필수)
 * @param reviewerId 확인 요청을 받을 승인자(필수). {@code APPROVE} 권한이 있는 사용 중인 계정, 본인도 된다
 */
public record UnplannedReceiptRequest(
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID counterpartyPartnerId,
        UUID tradeDocumentId,
        @Size(max = 100) String referenceNo,
        @NotNull UnplannedReason reasonCode,
        @NotBlank String reason,
        String note,
        UUID reviewerId,
        @NotEmpty List<@NotNull @Valid UnplannedReceiptLine> lines) {

    /** @param serials 시리얼 제품이면 수량만큼(시리얼을 모르면 빈 값). 아니면 비운다 */
    public record UnplannedReceiptLine(
            @NotNull UUID productId,
            @NotNull UUID locationId,
            @NotNull @Positive Integer quantity,
            List<@Size(max = 100) String> serials) {}
}
