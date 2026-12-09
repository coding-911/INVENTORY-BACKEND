package kr.co.unipoint.asset.loan.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * 대차 품목 하나. 장비는 받기·출고할 때 정한다.
 *
 * @param id 수정할 때 기존 줄. 새 줄이면 비운다(만들 때는 쓰지 않는다)
 */
public record LoanLineRequest(
        UUID id, @NotNull UUID productId, @NotNull @Positive Integer quantity, String note) {}
