package kr.co.unipoint.asset.partner.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.partner.domain.Contact;
import kr.co.unipoint.asset.partner.domain.ContactFields;
import kr.co.unipoint.asset.partner.domain.ContactRepository;
import kr.co.unipoint.asset.partner.domain.Partner;
import kr.co.unipoint.asset.partner.domain.PartnerFields;
import kr.co.unipoint.asset.partner.domain.PartnerRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 거래처 목록·상세·등록·수정·삭제와 담당자 추가·수정·삭제 (API 목록 "거래처 …", "담당자 …"). 권한은 컨트롤러가 본다. */
@Service
public class PartnerService {

    private static final String BUSINESS_REG_NO_UNIQUE = "ux_partners_business_reg_no";

    private final PartnerRepository partners;
    private final ContactRepository contacts;
    private final PartnerQueries queries;
    private final PartnerUsages usages;

    PartnerService(
            PartnerRepository partners, ContactRepository contacts, PartnerQueries queries, PartnerUsages usages) {
        this.partners = partners;
        this.contacts = contacts;
        this.queries = queries;
        this.usages = usages;
    }

    /** 삭제된 거래처는 빼고 준다. 담당자는 주 담당자만 넣는다. */
    @Transactional(readOnly = true)
    public Page<PartnerView> list(PartnerFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 담당자 전부를 넣는다. 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public PartnerView get(UUID id) {
        return read(id);
    }

    /**
     * 사용 중으로 등록하고 담당자를 함께 넣는다. 검사 순서: 주 담당자가 둘 이상(400 {@code VALIDATION_FAILED}) → 사업자등록번호 겹침(삭제된 거래처
     * 포함, {@code PARTNER_BIZ_NO_DUPLICATE}, {@code details}에 기존 거래처).
     */
    @Transactional
    public PartnerView create(PartnerFields fields, List<ContactFields> contactFields, UUID actorId) {
        if (contactFields.stream().filter(c -> Boolean.TRUE.equals(c.primary())).count() > 1) {
            throw BusinessException.invalidField("contacts", "PRIMARY_DUPLICATE", "주 담당자는 한 명입니다");
        }
        checkBusinessRegNo(fields.businessRegNo());
        Partner partner = Partner.create(fields, actorId);
        save(partner);
        contacts.saveAllAndFlush(contactFields.stream()
                .map(c -> Contact.create(partner.id(), c, actorId))
                .toList());
        return read(partner.id());
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 사업자등록번호 겹침. 지금과 같은 번호는 바꾸지 않은 것으로 본다. 사용 중지에 따로 막는 조건은
     * 없다(새 처리에서 고를 수 없을 뿐, 지난 기록은 그대로).
     */
    @Transactional
    public PartnerView update(UUID id, int version, PartnerFields fields, UUID actorId) {
        Partner partner = find(id);
        partner.checkVersion(version);
        String newNo = fields.businessRegNo();
        if (newNo != null && !newNo.isBlank() && !newNo.equals(partner.businessRegNo())) {
            checkBusinessRegNo(newNo);
        }
        partner.change(fields, actorId);
        save(partner);
        return read(id);
    }

    /**
     * 이력이 없는 거래처만 소프트 삭제하고 담당자도 함께 지운다. 검사 순서: 없음 404 → version → 이력({@code PARTNER_HAS_HISTORY}). 사업자등록번호는
     * 다시 쓸 수 없다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        // 행을 잠근다. 이 거래처를 새로 가리키는 쪽(외부 위치 등록 등)은 공유 잠금을 잡으므로, 이력 확인과 삭제 사이에 새 기록이 생기지 않는다.
        Partner partner = partners.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        partner.checkVersion(version);
        if (usages.hasHistory(id)) {
            throw new BusinessException(ErrorCode.PARTNER_HAS_HISTORY);
        }
        partner.delete(actorId);
        partners.saveAndFlush(partner);
        contacts.deleteAllOfPartner(id, actorId, Instant.now());
    }

    /** 거래처가 없거나 삭제됐으면 404. 주 담당자로 넣으면 기존 주 담당자를 푼다. 거래처 행을 잠가 주 담당자가 둘이 되지 않게 한다. */
    @Transactional
    public ContactView addContact(UUID partnerId, ContactFields fields, UUID actorId) {
        partners.findForUpdate(partnerId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Contact contact = contacts.saveAndFlush(Contact.create(partnerId, fields, actorId));
        if (contact.primary()) {
            contacts.clearPrimaryExcept(partnerId, contact.id(), actorId, Instant.now());
        }
        return readContact(contact.id());
    }

    /** 검사 순서: 없음 404 → version. 주 담당자로 바꾸면 기존 주 담당자를 푼다. 거래처 행을 잠가 주 담당자가 둘이 되지 않게 한다. */
    @Transactional
    public ContactView updateContact(UUID id, int version, ContactFields fields, UUID actorId) {
        Contact contact = findContact(id);
        partners.findForUpdate(contact.partnerId()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        contact.checkVersion(version);
        contact.change(fields, actorId);
        contacts.saveAndFlush(contact);
        if (Boolean.TRUE.equals(fields.primary())) {
            contacts.clearPrimaryExcept(contact.partnerId(), id, actorId, Instant.now());
        }
        return readContact(id);
    }

    /** 담당자를 가리키는 기록이 없어 항상 지울 수 있다. 검사 순서: 없음 404 → version. 주 담당자를 지우면 주 담당자가 없어진다. */
    @Transactional
    public void deleteContact(UUID id, int version, UUID actorId) {
        Contact contact = findContact(id);
        contact.checkVersion(version);
        contact.delete(actorId);
        contacts.saveAndFlush(contact);
    }

    private Partner find(UUID id) {
        return partners.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private Contact findContact(UUID id) {
        return contacts.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private PartnerView read(UUID id) {
        PartnerView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withDetail(queries.findContacts(id), usages.hasHistory(id));
    }

    private ContactView readContact(UUID id) {
        return queries.findContact(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /** 삭제된 거래처까지 본다. 겹치면 {@code details}에 기존 거래처 id·이름. */
    private void checkBusinessRegNo(String businessRegNo) {
        if (businessRegNo == null || businessRegNo.isBlank()) {
            return;
        }
        queries.findByBusinessRegNo(businessRegNo).ifPresent(existing -> {
            throw new BusinessException(ErrorCode.PARTNER_BIZ_NO_DUPLICATE, existing);
        });
    }

    /**
     * 같은 번호로 동시에 등록·변경하면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. 이때 트랜잭션이 깨져 기존 거래처를 다시 읽지 못하므로 {@code
     * details}는 비운다.
     */
    private void save(Partner partner) {
        try {
            partners.saveAndFlush(partner);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(BUSINESS_REG_NO_UNIQUE)) {
                throw new BusinessException(ErrorCode.PARTNER_BIZ_NO_DUPLICATE);
            }
            throw e;
        }
    }
}
