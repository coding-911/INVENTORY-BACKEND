package kr.co.unipoint.asset.partner.web;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.ApiResponse;
import kr.co.unipoint.asset.common.api.PageResponse;
import kr.co.unipoint.asset.partner.application.PartnerFilter;
import kr.co.unipoint.asset.partner.application.PartnerService;
import kr.co.unipoint.asset.partner.domain.ContactFields;
import kr.co.unipoint.asset.partner.domain.PartnerFields;
import kr.co.unipoint.asset.partner.domain.PartnerRole;
import kr.co.unipoint.asset.partner.web.request.ContactCreateRequest;
import kr.co.unipoint.asset.partner.web.request.ContactUpdateRequest;
import kr.co.unipoint.asset.partner.web.request.PartnerCreateRequest;
import kr.co.unipoint.asset.partner.web.request.PartnerUpdateRequest;
import kr.co.unipoint.asset.partner.web.request.PartnerVersionRequest;
import kr.co.unipoint.asset.partner.web.response.ContactResponse;
import kr.co.unipoint.asset.partner.web.response.PartnerResponse;
import kr.co.unipoint.asset.partner.web.response.PartnerResponseMapper;
import kr.co.unipoint.asset.user.api.LoginUser;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 거래처 목록·상세·등록·수정·삭제와 담당자 추가·수정·삭제 (API 목록 "거래처 …", "담당자 …"). 조회는 로그인한 누구나, 나머지는 {@code PARTNER_MANAGE}
 * (권한 매트릭스 2절).
 */
@RestController
@RequestMapping("/api/v1/partner")
class PartnerController {

    private final PartnerService partnerService;
    private final PartnerResponseMapper mapper;

    PartnerController(PartnerService partnerService, PartnerResponseMapper mapper) {
        this.partnerService = partnerService;
        this.mapper = mapper;
    }

    /**
     * 삭제된 거래처는 나오지 않는다. 담당자는 주 담당자만 넣는다. 고르는 화면은 {@code isActive=true}.
     *
     * @param keyword 거래처명·사업자등록번호에 들어 있는 글자
     * @param role 구분, 여러 개 가능(하나라도 가진 거래처)
     * @param isActive 없으면 둘 다
     * @param pageable 정렬할 수 있는 항목: partnerName, businessRegNo, createdAt. 기본 partnerName 오름차순
     */
    @GetMapping
    ApiResponse<PageResponse<PartnerResponse>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) List<PartnerRole> role,
            @RequestParam(required = false) Boolean isActive,
            @ParameterObject @SortDefault("partnerName") Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(partnerService
                .list(new PartnerFilter(keyword, role, isActive), pageable)
                .map(mapper::toResponse)));
    }

    /** 사업자등록번호가 겹치면(삭제된 거래처 포함) 400 {@code PARTNER_BIZ_NO_DUPLICATE}, {@code details}에 기존 거래처 id·이름. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<PartnerResponse> create(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody PartnerCreateRequest request) {
        PartnerFields fields = new PartnerFields(
                request.partnerName(),
                request.businessRegNo(),
                request.address(),
                request.phone(),
                request.roles(),
                null,
                request.note());
        List<ContactFields> contacts = request.contacts() == null
                ? List.of()
                : request.contacts().stream().map(PartnerController::fields).toList();
        return ApiResponse.created(mapper.toResponse(partnerService.create(fields, contacts, user.id())));
    }

    /** 삭제된 거래처는 404. */
    @GetMapping("/{id}")
    ApiResponse<PartnerResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(mapper.toResponse(partnerService.get(id)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<PartnerResponse> update(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody PartnerUpdateRequest request) {
        PartnerFields fields = new PartnerFields(
                request.partnerName(),
                request.businessRegNo(),
                request.address(),
                request.phone(),
                request.roles(),
                request.isActive(),
                request.note());
        return ApiResponse.ok(mapper.toResponse(partnerService.update(id, request.version(), fields, user.id())));
    }

    /** 이력이 있으면 400 {@code PARTNER_HAS_HISTORY}. 담당자도 함께 지운다. */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<Void> delete(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody PartnerVersionRequest request) {
        partnerService.delete(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    /** 거래처가 없거나 삭제됐으면 404. */
    @PostMapping("/{id}/contact")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<ContactResponse> addContact(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ContactCreateRequest request) {
        return ApiResponse.created(mapper.toResponse(partnerService.addContact(id, fields(request), user.id())));
    }

    @PatchMapping("/contact/{id}")
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<ContactResponse> updateContact(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody ContactUpdateRequest request) {
        ContactFields fields = new ContactFields(
                request.name(),
                request.department(),
                request.position(),
                request.phone(),
                request.email(),
                request.isPrimary());
        return ApiResponse.ok(
                mapper.toResponse(partnerService.updateContact(id, request.version(), fields, user.id())));
    }

    @DeleteMapping("/contact/{id}")
    @PreAuthorize("hasAuthority('PARTNER_MANAGE')")
    ApiResponse<Void> deleteContact(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable UUID id,
            @Valid @RequestBody PartnerVersionRequest request) {
        partnerService.deleteContact(id, request.version(), user.id());
        return ApiResponse.ok(null);
    }

    private static ContactFields fields(ContactCreateRequest request) {
        return new ContactFields(
                request.name(),
                request.department(),
                request.position(),
                request.phone(),
                request.email(),
                request.isPrimary());
    }
}
