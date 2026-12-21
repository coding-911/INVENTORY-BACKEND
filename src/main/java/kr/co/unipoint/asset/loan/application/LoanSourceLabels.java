package kr.co.unipoint.asset.loan.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.TransactionSourceLabels;
import org.springframework.stereotype.Component;

/** 대차 입출고·정산처럼 대차 문서가 출처인 처리의 출처 이름(대차 번호). */
@Component
class LoanSourceLabels implements TransactionSourceLabels {

    private final LoanMovementQueries queries;

    LoanSourceLabels(LoanMovementQueries queries) {
        this.queries = queries;
    }

    @Override
    public String sourceType() {
        return "LOAN_DOCUMENT";
    }

    @Override
    public Map<UUID, String> labels(Collection<UUID> sourceIds) {
        return sourceIds.isEmpty() ? Map.of() : queries.loanNos(sourceIds);
    }
}
