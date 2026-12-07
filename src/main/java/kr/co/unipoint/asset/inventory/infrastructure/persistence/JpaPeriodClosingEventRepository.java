package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingEvent;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingEventRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link PeriodClosingEventRepository}의 Spring Data 구현. */
interface JpaPeriodClosingEventRepository
        extends JpaRepository<PeriodClosingEvent, UUID>, PeriodClosingEventRepository {}
