package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 거래 문서 등록 요청 (API 목록 "거래 문서 등록"). 작성 중으로 만든다. 선택 항목의 빈 문자열은 값 없음 (API 명세서 1.9).
 *
 * @param projectId 진행 중인 프로젝트
 * @param partnerId 사용 중인 거래처
 * @param documentNo 거래처 문서번호. 같은 거래처 안에서 삭제된 문서와도 겹칠 수 없다(INV-31)
 * @param lines 품목. 비워 두고 나중에 더해도 된다(확정 전까지)
 */
public record TradeDocumentCreateRequest(
        @NotNull UUID projectId,
        @NotNull TradeType tradeType,
        @NotNull UUID partnerId,
        @Size(max = 50) String documentNo,
        @NotNull @MinDate LocalDate documentDate,
        String note,
        @NotNull List<@Valid @NotNull TradeLineCreateRequest> lines) {}
