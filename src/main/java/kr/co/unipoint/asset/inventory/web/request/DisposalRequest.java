package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.UUID;

/**
 * 폐기 요청 (API 목록 "폐기 요청"). 자사 창고 위치의 자사 소유 불량 재고만 폐기한다. 업무 날짜는 받지 않는다(승인한 날로 기록한다).
 *
 * @param reason 사유(필수)
 * @param reviewerId 승인 요청을 받을 승인자(필수). {@code APPROVE} 권한이 있는 사용 중인 계정, 본인도 된다
 */
public record DisposalRequest(
        @NotBlank String reason,
        UUID reviewerId,
        String note,
        @NotEmpty List<@NotNull @Valid DisposalLine> lines) {

    /**
     * @param locationId 자사 창고 위치
     * @param equipmentIds 시리얼 제품이면 폐기할 장비(수량만큼). 아니면 비운다
     */
    public record DisposalLine(
            @NotNull UUID productId,
            @NotNull UUID locationId,
            @NotNull @Positive Integer quantity,
            List<@NotNull UUID> equipmentIds) {}
}
