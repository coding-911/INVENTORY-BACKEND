package kr.co.unipoint.asset.loan.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 대차 문서 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LoanDocumentRepository {

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<LoanDocument> findForUpdate(UUID id);

    LoanDocument saveAndFlush(LoanDocument document);

    /** 그 품목들(뺀 줄 포함)이 있는 문서 id. 잠그지 않는다. 문서는 {@link #findForUpdate}로 id 순서대로 잠근다. */
    List<UUID> findIdsByLines(Collection<UUID> lineIds);

    /** 대차 번호 {@code LN-만든 날-번호}의 번호. 시퀀스 {@code loan.sq_loan_documents_no}. */
    long nextNumber();

    /** 문서의 가장 큰 줄 번호(뺀 줄 포함). 줄이 없으면 0. */
    int maxLineNo(UUID loanId);

    /** 삭제된 문서를 잠근다(FOR UPDATE). 없거나 삭제되지 않았으면 빈 값. */
    Optional<DeletedLoan> lockDeleted(UUID id);

    /** 삭제 표시를 지우고 version을 올린다. {@link #lockDeleted} 뒤에 부른다. */
    void restore(UUID id, UUID actorId);
}
