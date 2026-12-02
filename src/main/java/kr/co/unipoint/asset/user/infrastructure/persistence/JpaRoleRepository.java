package kr.co.unipoint.asset.user.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.user.domain.Role;
import kr.co.unipoint.asset.user.domain.RoleRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * {@link RoleRepository}의 Spring Data 구현. 겹침 확인은 {@code @SQLRestriction}을 피하려고 SQL로 쓴다(삭제된 역할까지 봐야 해서).
 */
interface JpaRoleRepository extends JpaRepository<Role, UUID>, RoleRepository {

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM auth.roles WHERE code = :code)", nativeQuery = true)
    boolean existsByCode(String code);

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM auth.roles WHERE name = :name)", nativeQuery = true)
    boolean existsByName(String name);

    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM auth.roles WHERE name = :name AND id <> :id)", nativeQuery = true)
    boolean existsByNameAndIdNot(String name, UUID id);

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Role r WHERE r.id = :id")
    Optional<Role> findForDelete(UUID id);
}
