package kr.co.unipoint.asset.product.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 구성 묶음 수정 요청 (API 목록 "구성 묶음 수정"). 보낸 항목만 바꾼다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param note 빈 문자열이면 지운다
 * @param isActive false면 사용 중지. 납품에 쓴 묶음은 삭제 대신 사용 중지한다
 * @param components 보내면 구성품을 통째로 바꾼다. 지난 납품은 그대로다
 */
public record BundleUpdateRequest(
        @NotNull Integer version,

        @Size(max = 30) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String bundleCode,

        @Size(max = 200) @Pattern(regexp = "(?s).*\\S.*", message = "비어 있을 수 없습니다")
        String bundleName,

        String note,
        Boolean isActive,
        List<@NotNull @Valid BundleComponentRequest> components) {}
