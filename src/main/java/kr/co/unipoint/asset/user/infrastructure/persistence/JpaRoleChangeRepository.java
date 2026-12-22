package kr.co.unipoint.asset.user.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.user.domain.RoleChange;
import kr.co.unipoint.asset.user.domain.RoleChangeRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link RoleChangeRepository}의 Spring Data 구현. */
interface JpaRoleChangeRepository extends JpaRepository<RoleChange, UUID>, RoleChangeRepository {}
