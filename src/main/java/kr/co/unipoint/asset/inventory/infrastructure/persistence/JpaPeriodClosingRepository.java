package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.PeriodClosing;
import kr.co.unipoint.asset.inventory.domain.PeriodClosingRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link PeriodClosingRepository}의 Spring Data 구현. 달은 {@code uq_period_closings_period}로 찾는다. */
interface JpaPeriodClosingRepository extends JpaRepository<PeriodClosing, UUID>, PeriodClosingRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PeriodClosing c WHERE c.period = :period")
    Optional<PeriodClosing> findForUpdate(String period);
}
