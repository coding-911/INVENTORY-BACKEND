package kr.co.unipoint.asset.project.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 프로젝트 화면 조회. 삭제된 프로젝트는 없는 것으로 본다. 구현은 {@code infrastructure/persistence}. */
public interface ProjectQueries {

    /** 프로젝트 id → "코드 이름". 삭제된 프로젝트도 준다(처리 이력의 출처). */
    Map<UUID, String> labels(Collection<UUID> ids);

    /** {@code documents}는 null로 채운다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<ProjectView> findPage(ProjectFilter filter, Pageable pageable);

    /** {@code documents}는 null로 채운다. */
    Optional<ProjectView> findById(UUID id);

    /** 삭제되지 않은 문서 중 문서일 최신 {@code limit}건. */
    List<ProjectView.DocumentSummary> findRecentDocuments(UUID projectId, int limit);

    /** 삭제되지 않은 문서 수. */
    int countDocuments(UUID projectId);
}
