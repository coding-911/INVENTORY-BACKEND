package kr.co.unipoint.asset.loan.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 대차 정산 기록 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LoanSettlementRepository {

    /** 그 처리 묶음의 확정 정산 기록. 잠그지 않는다. */
    List<LoanSettlement> findPostedByTransaction(UUID transactionId);

    /** 그 처리 묶음의 확정 정산 기록을 id 순서로 잠근다. 대차 문서를 잠근 뒤 부른다. */
    List<LoanSettlement> lockPostedByTransaction(UUID transactionId);

    /** 그 대차 품목들의 승인 대기 정산 기록을 id 순서로 잠근다. 대차 문서를 잠근 뒤 부른다. */
    List<LoanSettlement> lockPendingByLines(Collection<UUID> loanLineIds);

    /** 잠근다. 대차 문서를 잠근 뒤 부른다. */
    Optional<LoanSettlement> lockById(UUID id);

    /** 잠그지 않는다. */
    Optional<LoanSettlement> findById(UUID id);

    <S extends LoanSettlement> List<S> saveAllAndFlush(Iterable<S> settlements);

    <S extends LoanSettlement> S saveAndFlush(S settlement);

    /** 그 거래 문서를 전환 문서로 쓰는 다른 대차 문서가 있는지(삭제된 문서 포함). */
    boolean convertedByOther(UUID tradeDocumentId, UUID loanId);

    /** 그 대차 문서의 확정된 전환 정산(거래 문서가 있는 것) 수. 대차 문서를 잠근 뒤 부른다. */
    long countPostedConversions(UUID loanId);

    /** 그 대차 품목들의 문서 id. */
    List<UUID> loanIdsOfLines(Collection<UUID> loanLineIds);
}
