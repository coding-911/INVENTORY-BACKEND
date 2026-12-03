package kr.co.unipoint.asset.project.domain;

import java.util.Optional;
import java.util.UUID;

/** 프로젝트 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ProjectRepository {

    /**
     * 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). 상태 바꾸기·삭제가 잡아, 확인한 문서 상태가 끝날 때까지 그대로이게 한다(문서 등록·이동은 공유
     * 잠금을 잡는다).
     */
    Optional<Project> findForUpdate(UUID id);

    /** 행을 공유 잠금(FOR SHARE)하고 상태를 준다. 문서를 새로 붙이기 전에 부른다. 없거나 삭제됐으면 빈 값. */
    Optional<ProjectStatus> lockStatus(UUID id);

    Project saveAndFlush(Project project);
}
