package kr.co.unipoint.asset.partner.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.partner.domain.Partner;
import kr.co.unipoint.asset.partner.domain.PartnerRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link PartnerRepository}의 Spring Data 구현. */
interface JpaPartnerRepository extends JpaRepository<Partner, UUID>, PartnerRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Partner p WHERE p.id = :id")
    Optional<Partner> findForUpdate(UUID id);

    @Override
    @Query(
            value = "SELECT is_active FROM partner.partners WHERE id = :id AND deleted_at IS NULL FOR SHARE",
            nativeQuery = true)
    Optional<Boolean> lockActive(UUID id);
}
