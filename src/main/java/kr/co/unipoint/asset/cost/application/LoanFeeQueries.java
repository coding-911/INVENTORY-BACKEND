package kr.co.unipoint.asset.cost.application;

import java.util.Optional;
import java.util.UUID;

/** 대여료 조회. 구현은 {@code infrastructure/persistence}. */
public interface LoanFeeQueries {

    /**
     * 삭제되지 않은 대차 문서의 방향과 대여료. 없거나 삭제된 문서면 빈 값.
     *
     * @return direction은 {@code IN}·{@code OUT}
     */
    Optional<LoanFeeLookup> find(UUID loanDocumentId);

    record LoanFeeLookup(String direction, LoanFeeView fee) {}
}
