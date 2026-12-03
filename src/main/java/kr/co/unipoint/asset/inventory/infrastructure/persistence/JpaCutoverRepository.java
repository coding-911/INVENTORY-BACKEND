package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kr.co.unipoint.asset.inventory.domain.Cutover;
import kr.co.unipoint.asset.inventory.domain.CutoverRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link CutoverRepository}의 Spring Data 구현. */
interface JpaCutoverRepository extends JpaRepository<Cutover, Short>, CutoverRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cutover c WHERE c.id = 1")
    Optional<Cutover> findForUpdate();
}
