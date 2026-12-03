package kr.co.unipoint.asset.partner.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 담당자 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ContactRepository {

    /** 삭제된 것은 없다고 본다. */
    Optional<Contact> findById(UUID id);

    Contact saveAndFlush(Contact contact);

    <S extends Contact> List<S> saveAllAndFlush(Iterable<S> contacts);

    /** 거래처의 다른 담당자를 주 담당자에서 푼다. 바뀐 담당자의 version이 오른다. */
    void clearPrimaryExcept(UUID partnerId, UUID contactId, UUID actorId, Instant now);

    /** 거래처를 지울 때 담당자도 소프트 삭제한다. */
    void deleteAllOfPartner(UUID partnerId, UUID actorId, Instant now);
}
