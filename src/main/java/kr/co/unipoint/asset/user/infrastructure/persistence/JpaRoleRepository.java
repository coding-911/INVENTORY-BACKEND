package kr.co.unipoint.asset.user.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.user.domain.Role;
import kr.co.unipoint.asset.user.domain.RoleRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** {@link RoleRepository}의 Spring Data 구현. */
interface JpaRoleRepository extends JpaRepository<Role, UUID>, RoleRepository {

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Role r WHERE r.id = :id")
    Optional<Role> findForDelete(UUID id);
}
