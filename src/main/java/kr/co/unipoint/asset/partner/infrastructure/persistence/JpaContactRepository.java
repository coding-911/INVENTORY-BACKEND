package kr.co.unipoint.asset.partner.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;
import kr.co.unipoint.asset.partner.domain.Contact;
import kr.co.unipoint.asset.partner.domain.ContactRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** {@link ContactRepository}의 Spring Data 구현. 여러 담당자를 한 번에 바꾸는 것은 SQL로 쓴다. */
interface JpaContactRepository extends JpaRepository<Contact, UUID>, ContactRepository {

    @Override
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE partner.contacts
            SET is_primary = false, version = version + 1, updated_at = :now, updated_by = :actorId
            WHERE partner_id = :partnerId AND is_primary AND id <> :contactId AND deleted_at IS NULL
            """, nativeQuery = true)
    void clearPrimaryExcept(UUID partnerId, UUID contactId, UUID actorId, Instant now);

    @Override
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE partner.contacts
            SET deleted_at = :now, deleted_by = :actorId
            WHERE partner_id = :partnerId AND deleted_at IS NULL
            """, nativeQuery = true)
    void deleteAllOfPartner(UUID partnerId, UUID actorId, Instant now);
}
