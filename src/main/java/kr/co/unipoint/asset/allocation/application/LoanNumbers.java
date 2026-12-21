package kr.co.unipoint.asset.allocation.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.api.LoanRepayTargets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 차입 상환 배정의 대차 번호. 배정 조회는 대차 테이블을 읽지 않으므로 loan 모듈에 한 번에 묻는다. loan 모듈이 없으면 빈 값. */
@Component
class LoanNumbers {

    private final ObjectProvider<LoanRepayTargets> loans;

    LoanNumbers(ObjectProvider<LoanRepayTargets> loans) {
        this.loans = loans;
    }

    /** null id는 건너뛴다. */
    Map<UUID, String> of(Collection<UUID> loanDocumentIds) {
        List<UUID> ids =
                loanDocumentIds.stream().filter(Objects::nonNull).distinct().toList();
        LoanRepayTargets targets = loans.getIfAvailable();
        return ids.isEmpty() || targets == null ? Map.of() : targets.loanNos(ids);
    }
}
