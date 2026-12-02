package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.UserAccount;
import kr.co.unipoint.asset.user.domain.UserAccountRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link UserAccountRepository}의 Spring Data 구현. */
interface JpaUserAccountRepository extends JpaRepository<UserAccount, UUID>, UserAccountRepository {}
