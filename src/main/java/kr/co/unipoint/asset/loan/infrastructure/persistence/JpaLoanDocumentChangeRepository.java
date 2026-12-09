package kr.co.unipoint.asset.loan.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChange;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link LoanDocumentChangeRepository}의 Spring Data 구현. */
interface JpaLoanDocumentChangeRepository
        extends JpaRepository<LoanDocumentChange, UUID>, LoanDocumentChangeRepository {}
