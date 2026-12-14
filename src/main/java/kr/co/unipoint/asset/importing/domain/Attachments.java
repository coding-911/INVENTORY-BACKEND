package kr.co.unipoint.asset.importing.domain;

import java.util.UUID;

/** 첨부 저장소. 구현은 {@code infrastructure/persistence}. */
public interface Attachments {

    /** 새 첨부 id(UUID v7, DB {@code uuidv7()}). 파일을 먼저 쓰고 같은 id로 행을 넣는다. */
    UUID newId();

    /** 첨부 행을 넣는다. 첨부는 올린 뒤 바뀌지 않는다(INV-86). */
    void insert(NewAttachment attachment);

    /** 뗀다(소프트 삭제). 이미 뗐으면 바꾸지 않는다. @return 뗐으면 true */
    boolean detach(UUID id, UUID actorId);

    /**
     * @param id 앱에서 만든 UUID v7(저장 경로에도 쓴다)
     * @param storageKey 최상위 폴더 기준 상대 경로
     * @param contentHash SHA-256 16진수 64자
     */
    record NewAttachment(
            UUID id,
            AttachmentTargetType targetType,
            UUID targetId,
            String originalName,
            String contentType,
            String storageKey,
            String contentHash,
            long sizeBytes,
            String note,
            UUID uploadedBy) {}
}
