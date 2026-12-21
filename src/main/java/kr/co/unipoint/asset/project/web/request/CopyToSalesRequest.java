package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.MinDate;

/**
 * 매입을 매출로 복사 요청. 프로젝트는 원본 문서의 것이다.
 *
 * @param partnerId 매출 거래처(고객사)
 * @param documentNo 없으면 비워 둔다
 * @param documentDate 없으면 오늘
 */
public record CopyToSalesRequest(
        @NotNull UUID partnerId,
        @Size(max = 50) String documentNo,
        @MinDate LocalDate documentDate) {}
