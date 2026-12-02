package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.UserAccount;
import kr.co.unipoint.asset.user.domain.UserAccountRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** {@link UserAccountRepository}의 Spring Data 구현. */
interface JpaUserAccountRepository extends JpaRepository<UserAccount, UUID>, UserAccountRepository {

    /** {@code @SQLRestriction}을 피하려고 SQL로 쓴다(삭제된 계정까지 봐야 해서). */
    @Override
    @Query(value = "SELECT EXISTS (SELECT 1 FROM auth.users WHERE login_id = :loginId)", nativeQuery = true)
    boolean existsByLoginId(String loginId);

    @Override
    @Query(value = "SELECT last_login_at IS NULL FROM auth.users WHERE id = :id FOR UPDATE", nativeQuery = true)
    boolean lockNeverLoggedIn(UUID id);
}
