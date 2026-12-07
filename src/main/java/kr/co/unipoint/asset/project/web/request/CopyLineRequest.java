package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * 한쪽에만 있는 품목을 반대쪽 문서로 복사 요청.
 *
 * @param sourceLineIds 비교 응답의 품목 id. 같은 제품은 한 번만
 * @param targetDocumentId 품목을 더할 반대쪽 문서(작성 중·확정)
 * @param targetVersion 그 문서의 값 (API 명세서 1.6)
 */
public record CopyLineRequest(
        @NotEmpty List<@NotNull UUID> sourceLineIds,
        @NotNull UUID targetDocumentId,
        @NotNull Integer targetVersion) {}
