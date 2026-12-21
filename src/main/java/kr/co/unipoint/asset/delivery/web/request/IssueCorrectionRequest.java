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
import kr.co.unipoint.asset.delivery.web.request.IssueRequest.IssueBundle;
import kr.co.unipoint.asset.delivery.web.request.IssueRequest.IssueLine;

/**
 * 창고 출고 정정 요청 (API 목록 "창고 출고 정정"). 창고 출고 요청과 같은 본문에 정정 사유를 더한다. 원래 묶음의 남은 줄을 모두 취소하고 이 본문으로 다시 기록한다.
 *
 * @param reason 정정 사유
 * @param bundle 구성 묶음 납품으로 다시 기록하면 묶음과 세트 수
 */
public record IssueCorrectionRequest(
        @NotBlank String reason,
        @NotNull @MinDate LocalDate businessDate,
        @NotNull UUID tradeDocumentId,
        @Size(max = 300) String place,
        @Size(max = 100) String referenceNo,
        String note,
        @Valid IssueBundle bundle,
        @NotEmpty List<@NotNull @Valid IssueLine> lines) {

    /** 창고 출고 요청으로 바꾼다. */
    public IssueRequest issue() {
        return new IssueRequest(businessDate, tradeDocumentId, place, referenceNo, note, bundle, lines);
    }
}
