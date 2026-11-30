package kr.co.unipoint.asset.user.internal;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** 삭제된 계정은 {@link UserAccount}의 {@code @SQLRestriction}으로 보이지 않는다. */
interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    boolean existsByLoginId(String loginId);

    boolean existsByLoginIdAndIdNot(String loginId, UUID id);
}
