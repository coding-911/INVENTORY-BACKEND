package kr.co.unipoint.asset.loan.application;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.TransactionReversals;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import org.springframework.stereotype.Component;

/**
 * 처리 취소가 대차 품목에 하는 일 (재고 원장 처리 규칙 10절, #89): 차입 받기·대여 출고·대차에 연결한 초기 재고를 취소하면 그 품목의 받은·내보낸 수량을 내린다.
 * 그 사이 정산한 수량 아래로는 내릴 수 없다({@code REVERSAL_NOT_ALLOWED}, {@code reason} {@code LOAN_SETTLED}). 임시 설치는 수량을 바꾸지 않아 할
 * 일이 없다.
 */
@Component
class LoanTransactionReversals implements TransactionReversals {

    private final LoanDocumentRepository documents;

    LoanTransactionReversals(LoanDocumentRepository documents) {
        this.documents = documents;
    }

    @Override
    public void lock(Reversal reversal) {
        Map<UUID, LoanDocument> locked = lockDocuments(reversal);
        for (ReversedLoanLine reversed : reversal.loanLines()) {
            LoanLine line = line(locked, reversed.loanLineId());
            if (line != null && line.movedQuantity() - reversed.quantity() < line.settledQuantity()) {
                throw new BusinessException(
                        ErrorCode.REVERSAL_NOT_ALLOWED,
                        "그 대차 품목을 이미 정산해 되돌릴 수 없습니다. 정산을 먼저 취소합니다",
                        null,
                        Map.of("reason", "LOAN_SETTLED", "loanLineId", line.id()));
            }
        }
    }

    @Override
    public void reversed(Reversal reversal, UUID actorId) {
        Map<UUID, LoanDocument> locked = lockDocuments(reversal);
        for (ReversedLoanLine reversed : reversal.loanLines()) {
            LoanDocument document = owner(locked, reversed.loanLineId());
            if (document != null) {
                document.move(line(locked, reversed.loanLineId()), -reversed.quantity());
            }
        }
        locked.values().forEach(documents::saveAndFlush);
    }

    /** 품목이 있는 문서를 id 순서로 잠근다. 같은 트랜잭션에서 두 번 불러도 같은 엔티티를 돌려준다. */
    private Map<UUID, LoanDocument> lockDocuments(Reversal reversal) {
        Map<UUID, LoanDocument> locked = new TreeMap<>();
        if (reversal.loanLines().isEmpty()) {
            return locked;
        }
        for (UUID id : documents.findIdsByLines(
                reversal.loanLines().stream().map(ReversedLoanLine::loanLineId).toList())) {
            locked.put(id, null);
        }
        locked.replaceAll((id, ignored) -> documents.findForUpdate(id).orElseThrow());
        return locked;
    }

    private static LoanDocument owner(Map<UUID, LoanDocument> locked, UUID lineId) {
        return locked.values().stream()
                .filter(d -> d.line(lineId).isPresent())
                .findFirst()
                .orElse(null);
    }

    private static LoanLine line(Map<UUID, LoanDocument> locked, UUID lineId) {
        LoanDocument document = owner(locked, lineId);
        return document == null ? null : document.line(lineId).orElseThrow();
    }
}
