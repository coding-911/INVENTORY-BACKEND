package kr.co.unipoint.asset.loan.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.api.LoanRepayTargets;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import org.springframework.stereotype.Component;

/** {@link LoanRepayTargets}의 loan 구현: 같은 장비로 갚는(①) 진행 중인 차입만 차입 상환 배정의 대상이 된다(#89). */
@Component
class LoanRepayChecks implements LoanRepayTargets {

    private final LoanDocumentRepository documents;
    private final LoanMovementQueries movements;

    LoanRepayChecks(LoanDocumentRepository documents, LoanMovementQueries movements) {
        this.documents = documents;
        this.movements = movements;
    }

    @Override
    public void lockForRepay(UUID loanDocumentId, String field) {
        LoanDocument document = documents
                .findForUpdate(loanDocumentId)
                .orElseThrow(() -> BusinessException.invalidField(field, "NOT_FOUND", "없는 차입 문서입니다"));
        if (document.direction() != LoanDirection.IN
                || document.status() != LoanStatus.OPEN
                || document.settlementMethod() != SettlementMethod.IN_KIND) {
            throw LoanMovementService.stateInvalid("같은 장비로 갚는(①) 진행 중인 차입에만 상환 배정합니다", document);
        }
    }

    @Override
    public Map<UUID, String> loanNos(Collection<UUID> loanDocumentIds) {
        return movements.loanNos(loanDocumentIds);
    }
}
