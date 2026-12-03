package kr.co.unipoint.asset.partner.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.partner.domain.PartnerRole;

/**
 * 거래처 한 곳 (응답 객체 {@code Partner}, API 명세서 3절).
 *
 * @param roles CUSTOMER, SUPPLIER 순
 * @param primaryContact 주 담당자. 없으면 null
 * @param contacts 상세 조회에서만 채운다(삭제된 담당자 제외, 주 담당자 먼저). 목록에서는 null
 * @param updatedAt 고친 적이 없으면 null
 */
public record PartnerView(
        UUID id,
        String partnerName,
        String businessRegNo,
        String address,
        String phone,
        List<PartnerRole> roles,
        boolean active,
        String note,
        ContactView primaryContact,
        List<ContactView> contacts,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {

    public PartnerView withContacts(List<ContactView> value) {
        return new PartnerView(
                id,
                partnerName,
                businessRegNo,
                address,
                phone,
                roles,
                active,
                note,
                primaryContact,
                value,
                createdAt,
                updatedAt,
                version);
    }
}
