package kr.co.unipoint.asset.admin.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.admin.domain.ReviewRequest;
import kr.co.unipoint.asset.admin.domain.ReviewRequestRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link ReviewRequestRepository}의 Spring Data 구현. */
interface JpaReviewRequestRepository extends JpaRepository<ReviewRequest, UUID>, ReviewRequestRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReviewRequest r WHERE r.id = :id")
    Optional<ReviewRequest> lockById(UUID id);
}
