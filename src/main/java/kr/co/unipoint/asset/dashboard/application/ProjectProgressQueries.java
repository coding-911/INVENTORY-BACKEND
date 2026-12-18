package kr.co.unipoint.asset.dashboard.application;

import java.util.Optional;
import java.util.UUID;

/** 프로젝트 진행표 조회. 구현은 {@code infrastructure/persistence}. */
public interface ProjectProgressQueries {

    /** 없거나 삭제된 프로젝트면 비어 있다. */
    Optional<ProjectProgressView> find(UUID projectId);
}
