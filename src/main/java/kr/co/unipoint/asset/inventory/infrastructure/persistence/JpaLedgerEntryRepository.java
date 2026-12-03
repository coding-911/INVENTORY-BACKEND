package kr.co.unipoint.asset.inventory.infrastructure.persistence;

import java.util.UUID;
import kr.co.unipoint.asset.inventory.domain.LedgerEntry;
import kr.co.unipoint.asset.inventory.domain.LedgerEntryRepository;
import org.springframework.data.jpa.repository.JpaRepository;

/** {@link LedgerEntryRepository}의 Spring Data 구현. 엔티티가 {@code @Immutable}이라 UPDATE가 나가지 않는다. */
interface JpaLedgerEntryRepository extends JpaRepository<LedgerEntry, UUID>, LedgerEntryRepository {}
