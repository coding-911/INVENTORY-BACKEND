package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.inventory.web.request.OpeningRequest.OpeningLine;

/**
 * 초기 재고 정정 요청 (API 목록 "초기 재고 정정"). 초기 재고 넣기 요청과 같은 본문에 정정 사유를 더한다. 원래 묶음의 남은 줄을 모두 취소하고 이 본문으로 다시 기록한다.
 *
 * @param reason 정정 사유
 */
public record OpeningCorrectionRequest(
        @NotBlank String reason,
        @NotNull @MinDate LocalDate businessDate,
        String note,
        @NotEmpty List<@NotNull @Valid OpeningLine> lines) {

    /** 초기 재고 넣기 요청으로 바꾼다. */
    public OpeningRequest opening() {
        return new OpeningRequest(businessDate, note, lines);
    }
}
