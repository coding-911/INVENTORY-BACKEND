package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** 대여료 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LoanFees {

    /**
     * 대차 문서를 공유 잠금(FOR SHARE)해 대여료에 필요한 것을 준다. 잠근 동안 문서 삭제·정산이 기다린다. 없거나 삭제됐으면 빈 값.
     */
    Optional<FeeLoan> lockLoan(UUID loanDocumentId);

    /**
     * @param direction {@code IN}·{@code OUT}
     * @param status {@code OPEN}·{@code SETTLED}·{@code CANCELLED}
     * @param lastSettledDate 반영된(POSTED) 정산 중 가장 늦은 날. 정산 전이면 null
     */
    record FeeLoan(UUID id, String direction, String status, LocalDate dueDate, LocalDate lastSettledDate) {}

    /** 대여료를 쓰기 잠금(FOR UPDATE)해 읽는다. 없으면 빈 값. */
    Optional<LoanFee> lock(UUID loanDocumentId);

    void insert(LoanFee fee, UUID actorId);

    /** version이 맞을 때만 고친다. 고쳤으면 true. */
    boolean update(LoanFee fee, UUID actorId);

    void delete(UUID loanDocumentId);
}
