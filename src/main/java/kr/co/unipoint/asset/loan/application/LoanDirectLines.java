package kr.co.unipoint.asset.loan.application;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.api.DirectLoanLines;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import org.springframework.stereotype.Component;

/** {@link DirectLoanLines}의 loan 구현: 차입 직납이 대차 품목의 받은 수량을 올리고 직납 취소가 내린다(INV-40, #89). */
@Component
class LoanDirectLines implements DirectLoanLines {

    private final LoanDocumentRepository documents;

    LoanDirectLines(LoanDocumentRepository documents) {
        this.documents = documents;
    }

    @Override
    public Map<UUID, UUID> take(List<LoanTake> takes) {
        Map<UUID, LoanDocument> byLine =
                lock(takes.stream().map(LoanTake::loanLineId).toList());
        Map<LoanLine, Integer> requested = new LinkedHashMap<>();
        Map<LoanLine, LoanDocument> documentOf = new LinkedHashMap<>();
        Map<UUID, UUID> lenders = new LinkedHashMap<>();
        for (LoanTake take : takes) {
            LoanDocument document = byLine.get(take.loanLineId());
            LoanLine line =
                    document == null ? null : document.line(take.loanLineId()).orElse(null);
            if (line == null) {
                throw BusinessException.invalidField(take.field(), "NOT_FOUND", "없는 대차 품목입니다");
            }
            if (document.direction() != LoanDirection.IN || document.status() != LoanStatus.OPEN) {
                throw LoanMovementService.stateInvalid("진행 중인 차입의 품목만 차입 직납에 연결합니다", document);
            }
            if (document.settlementMethod() == SettlementMethod.RETURN_ORIGINAL) {
                throw new BusinessException(
                        ErrorCode.LOAN_NO_PERMANENT_DELIVERY,
                        "원물 반환(③) 방식 차입은 직납할 수 없습니다. 고객사 현장으로 받아 임시 설치합니다",
                        "INV-40",
                        Map.of("loanLineId", line.id()));
            }
            if (!line.productId().equals(take.productId())) {
                throw BusinessException.invalidField(take.field(), "LOAN_MISMATCH", "매출 품목과 대차 품목의 제품이 다릅니다");
            }
            requested.merge(line, take.quantity(), Integer::sum);
            documentOf.put(line, document);
            lenders.put(line.id(), document.partnerId());
        }
        requested.forEach((line, quantity) -> {
            if (quantity > line.movableQuantity()) {
                throw LoanMovementService.exceedsRemaining(line, quantity);
            }
        });
        requested.forEach((line, quantity) -> documentOf.get(line).move(line, quantity));
        documentOf.values().stream().distinct().forEach(documents::saveAndFlush);
        return lenders;
    }

    @Override
    public void giveBack(Map<UUID, Integer> quantities) {
        Map<UUID, LoanDocument> byLine = lock(quantities.keySet());
        quantities.forEach((lineId, quantity) -> {
            LoanDocument document = byLine.get(lineId);
            if (document == null) {
                return;
            }
            LoanLine line = document.line(lineId).orElseThrow();
            if (line.movedQuantity() - quantity < line.settledQuantity()) {
                throw new BusinessException(
                        ErrorCode.REVERSAL_NOT_ALLOWED,
                        "그 대차 품목을 이미 정산해 되돌릴 수 없습니다. 정산을 먼저 취소합니다",
                        null,
                        Map.of("reason", "LOAN_SETTLED", "loanLineId", lineId));
            }
            document.move(line, -quantity);
        });
        byLine.values().stream().distinct().forEach(documents::saveAndFlush);
    }

    /** 품목이 있는 문서를 id 순서로 잠근다. */
    private Map<UUID, LoanDocument> lock(Collection<UUID> lineIds) {
        Map<UUID, LoanDocument> byLine = new LinkedHashMap<>();
        Map<UUID, LoanDocument> locked = new TreeMap<>();
        documents.findIdsByLines(lineIds).forEach(id -> locked.put(id, null));
        locked.replaceAll((id, ignored) -> documents.findForUpdate(id).orElse(null));
        locked.values().stream()
                .filter(d -> d != null)
                .forEach(d -> d.lines().forEach(line -> byLine.put(line.id(), d)));
        return byLine;
    }
}
