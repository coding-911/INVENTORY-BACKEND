package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.UserChange;
import kr.co.unipoint.asset.user.domain.UserChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link UserChangeRepository}의 Spring Data 구현. */
interface JpaUserChangeRepository extends JpaRepository<UserChange, UUID>, UserChangeRepository {}
