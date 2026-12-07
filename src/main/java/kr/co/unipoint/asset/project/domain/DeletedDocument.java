package kr.co.unipoint.asset.project.domain;

import java.util.UUID;

/** 복구할 삭제된 문서(PRJ-05). 삭제된 행은 엔티티로 읽지 않아 필요한 값만 받는다. */
public record DeletedDocument(UUID projectId, int version) {}
