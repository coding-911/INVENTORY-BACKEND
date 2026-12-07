package kr.co.unipoint.asset.allocation.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.AllocationEvent;
import kr.co.unipoint.asset.allocation.domain.AllocationEventRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link AllocationEventRepository}의 Spring Data 구현. */
interface JpaAllocationEventRepository extends JpaRepository<AllocationEvent, UUID>, AllocationEventRepository {}
