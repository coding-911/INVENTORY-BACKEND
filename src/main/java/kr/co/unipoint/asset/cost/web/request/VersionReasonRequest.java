package kr.co.unipoint.asset.cost.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 부대비용 삭제 본문.
 *
 * @param reason 필수(금액 변경 이력에 남는다)
 */
public record VersionReasonRequest(
        @NotNull Integer version, @Size(max = 1000) String reason) {}
