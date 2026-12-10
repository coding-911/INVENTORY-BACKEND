package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 대차 문서 화면 조회. 구현은 {@code infrastructure/persistence}. {@code today}는 기한 지남 계산에 쓴다. */
public interface LoanQueries {

    /** 품목은 넣지 않는다. */
    Page<LoanDocumentView> findPage(LoanFilter filter, LocalDate today, Pageable pageable);

    /** 삭제된 문서도 준다. 품목·이력은 넣지 않는다. */
    Optional<LoanDocumentView> findById(UUID id, LocalDate today);

    /** 문서마다 빼지 않은 품목(줄 번호 순). */
    Map<UUID, List<LoanLineView>> findLines(Collection<UUID> loanIds);

    /** 오래된 것부터. */
    List<LoanChangeView> findChanges(UUID loanId);

    /** 정산 기록. 오래된 것부터(취소·반려 포함). */
    List<LoanSettlementView> findSettlements(UUID loanId);
}
