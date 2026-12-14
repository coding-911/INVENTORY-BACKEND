package kr.co.unipoint.asset.importing.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;

/** 첨부 조회. 구현은 {@code infrastructure/persistence}. */
public interface AttachmentQueries {

    /** 한 대상에 붙은, 떼지 않은 첨부. 올린 순서. */
    List<AttachmentView> findByTarget(AttachmentTargetType targetType, UUID targetId);

    /** 같은 내용(SHA-256)의 떼지 않은 첨부. 같은 내용 경고(#77)에 쓴다. */
    List<AttachmentView> findByContentHash(String contentHash);

    Optional<AttachmentView> findById(UUID id);
}
