package kr.co.unipoint.asset.project.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.domain.ProjectStatus;

/**
 * 응답 객체 {@code Project} (API 명세서 3절).
 *
 * @param customer 고객사. 없으면 null
 * @param isStock 스탁 상시 프로젝트인지. 상태를 바꾸거나 지울 수 없다(INV-65)
 * @param documents 프로젝트 하나를 돌려주는 응답(상세·만들기·수정)에만 넣는다(삭제되지 않은 문서 중 문서일 최신 20건). 목록에는 없다
 * @param documentCount 삭제되지 않은 문서 전체 수. {@code documents}가 있는 응답에만 넣는다
 * @param updatedAt 고친 적이 없으면 null
 */
public record ProjectResponse(
        UUID id,
        String projectCode,
        String projectName,
        PartnerRef customer,
        ProjectStatus status,
        boolean isStock,
        String note,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ProjectDocumentResponse> documents,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer documentCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version) {}
