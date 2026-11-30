package kr.co.unipoint.asset.user.internal;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** 삭제된 역할은 {@link Role}의 {@code @SQLRestriction}으로 보이지 않는다. */
interface RoleRepository extends JpaRepository<Role, UUID> {

    boolean existsByCode(String code);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, UUID id);

    /**
     * 역할 삭제용. 행을 잠가, 지우는 사이에 이 역할로 계정이 만들어지거나 계정의 역할이 이 역할로 바뀌지 않게 한다(R4). 계정 쪽도 같은 역할 행을 잠근 뒤
     * 쓴다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Role r WHERE r.id = :id")
    Optional<Role> findForDelete(UUID id);
}
