package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.ProjectStatus;

/**
 * 프로젝트 수정 요청 (API 목록 "프로젝트 수정"). 보낸 항목만 바꾼다. 메모는 빈 문자열이면 비운다.
 *
 * @param version 조회 응답의 값 (API 명세서 1.6)
 * @param status 완료는 작성 중·확정 문서가, 취소는 취소되지 않은 문서가 없어야 한다(INV-66). 스탁 프로젝트는 바꿀 수 없다(INV-65)
 */
public record ProjectUpdateRequest(
        @NotNull Integer version,

        @Size(max = 200) @Pattern(regexp = "(?s).*\\S.*", message = "비울 수 없습니다")
        String projectName,

        UUID customerId,
        String note,
        ProjectStatus status) {}
