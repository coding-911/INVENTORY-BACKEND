package kr.co.unipoint.asset.partner.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 거래처 화면 조회. 삭제된 거래처·담당자는 없는 것으로 본다. 구현은 {@code infrastructure/persistence}. */
public interface PartnerQueries {

    /** {@code contacts}는 null로 채운다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<PartnerView> findPage(PartnerFilter filter, Pageable pageable);

    /** {@code contacts}는 null로 채운다. */
    Optional<PartnerView> findById(UUID id);

    /** 주 담당자 먼저, 그다음 추가한 순서. */
    List<ContactView> findContacts(UUID partnerId);

    Optional<ContactView> findContact(UUID contactId);

    /** 이 사업자등록번호를 가진 거래처. 삭제된 거래처도 본다. */
    Optional<ExistingPartner> findByBusinessRegNo(String businessRegNo);

    /** 거래처 id → 이름. 삭제된 거래처도 준다. */
    Map<UUID, String> namesOf(Collection<UUID> ids);

    /** 사업자등록번호가 겹친 기존 거래처 ({@code PARTNER_BIZ_NO_DUPLICATE}의 {@code details}). */
    record ExistingPartner(UUID id, String partnerName) {}
}
