package kr.co.unipoint.asset.project.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.project.domain.TradeDocumentChange;
import kr.co.unipoint.asset.project.domain.TradeDocumentChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link TradeDocumentChangeRepository}의 Spring Data 구현. */
interface JpaTradeDocumentChangeRepository
        extends JpaRepository<TradeDocumentChange, UUID>, TradeDocumentChangeRepository {}
