package kr.co.unipoint.asset.user.api;

import java.util.List;
import java.util.UUID;

/**
 * 재고 담당자. 실사 담당자는 수량을 넣어야 하므로 {@code STOCK_OPERATE} 권한이 있는 사용 중인 계정이어야 한다. 보증 만료 알림(WARRANTY_EXPIRING)도
 * 이들이 받는다(#95). 구현은 user.
 */
public interface StockOperators {

    /** 지워지지 않은 사용 중인 계정이고 역할에 {@code STOCK_OPERATE}가 있으면 true. */
    boolean isStockOperator(UUID userId);

    /** 지워지지 않은 사용 중인 계정 중 역할에 {@code STOCK_OPERATE}가 있는 사람. */
    List<UUID> stockOperatorIds();
}
