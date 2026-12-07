package kr.co.unipoint.asset.inventory.web.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * 실사 제출 요청.
 *
 * @param reviewerId 차이가 있을 때 승인 요청을 받을 승인자({@code APPROVE} 권한이 있는 사용 중인 계정, 본인도 된다). 차이가 있는데 비었으면 400
 */
public record StockCountSubmitRequest(@NotNull Integer version, UUID reviewerId) {}
