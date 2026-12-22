package kr.co.unipoint.asset.partner.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.partner.domain.PartnerRole;

/**
 * 응답 객체 {@code Partner} (API 명세서 3절).
 *
 * @param roles CUSTOMER, SUPPLIER 순
 * @param primaryContact 주 담당자. 없으면 null
 * @param contacts 거래처 한 곳을 돌려주는 응답(상세·등록·수정)에만 넣는다(삭제된 담당자 제외, 주 담당자 먼저). 목록에는 없다
 * @param updatedAt 고친 적이 없으면 null
 * @param hasHistory 다른 기록(문서·대차·위치·처리 등)이 이 거래처를 가리킴. true면 지울 수 없다. {@code contacts}처럼 거래처 한 곳을 돌려주는 응답에만 넣는다
 */
public record PartnerResponse(
        UUID id,
        String partnerName,
        String businessRegNo,
        String address,
        String phone,
        List<PartnerRole> roles,
        boolean isActive,
        String note,
        ContactResponse primaryContact,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ContactResponse> contacts,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasHistory) {}
