package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.web.request.TransferRequest.TransferLine;

/**
 * 위치 옮기기 정정 요청 (API 목록 "위치 옮기기 정정"). 위치 옮기기 요청과 같은 본문에 정정 사유를 더한다. 원래 묶음의 남은 줄을 모두 취소하고 이 본문으로 다시 기록한다.
 *
 * @param reason 정정 사유
 */
public record TransferCorrectionRequest(
        @NotBlank String reason,
        @NotNull @MinDate LocalDate businessDate,
        String note,
        @NotEmpty List<@NotNull @Valid TransferLine> lines) {

    /** 위치 옮기기 요청으로 바꾼다. */
    public TransferRequest transfer() {
        return new TransferRequest(businessDate, note, lines);
    }
}
