package kr.co.unipoint.asset.delivery.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.delivery.web.request.ReceiptRequest.ReceiptLine;

/**
 * 발주 입고 정정 요청 (API 목록 "발주 입고 정정"). 발주 입고 요청과 같은 본문에 정정 사유를 더한다. 원래 묶음의 남은 줄을 모두 취소하고 이 본문으로 다시 기록한다.
 *
 * @param reason 정정 사유
 */
public record ReceiptCorrectionRequest(
        @NotBlank String reason,
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID tradeDocumentId,
        @Size(max = 100) String referenceNo,
        String note,
        @NotEmpty List<@NotNull @Valid ReceiptLine> lines) {

    /** 발주 입고 요청으로 바꾼다. */
    public ReceiptRequest receipt() {
        return new ReceiptRequest(businessDate, tradeDocumentId, referenceNo, note, lines);
    }
}
