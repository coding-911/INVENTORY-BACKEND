package kr.co.unipoint.asset.project.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 거래 문서 저장소. 구현은 {@code infrastructure/persistence}. */
public interface TradeDocumentRepository {

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<TradeDocument> findForUpdate(UUID id);

    /** 삭제된 것은 없다고 본다. 행을 공유 잠금한다(PESSIMISTIC_READ = FOR SHARE). 다른 모듈이 문서에 딸린 기록을 쓰는 동안 문서가 바뀌지 않게 한다. */
    Optional<TradeDocument> findForShare(UUID id);

    /** 삭제된 것은 없다고 본다. */
    Optional<TradeDocument> findById(UUID id);

    /** 빼지 않은 품목의 문서 id. 잠그지 않는다. */
    Optional<UUID> findDocumentIdByLine(UUID lineId);

    TradeDocument saveAndFlush(TradeDocument document);

    /** 문서의 가장 큰 줄 번호(뺀 줄 포함). 줄이 없으면 0. */
    int maxLineNo(UUID documentId);

    /** 같은 거래처의 같은 문서번호를 가진 문서(삭제된 것 포함, INV-31). 자기 자신은 {@code exceptId}로 뺀다. */
    Optional<DuplicateDocument> findDuplicate(UUID partnerId, String documentNo, UUID exceptId);

    /** 프로젝트의 삭제되지 않은 문서 중 이 상태들인 것이 있는지. 프로젝트 완료·취소 검사에 쓴다(INV-66). */
    boolean existsInProject(UUID projectId, Collection<String> statuses);

    /** 프로젝트에 문서가 있는지(삭제된 것 포함). 프로젝트 삭제 검사에 쓴다. */
    boolean existsAnyInProject(UUID projectId);

    /** 삭제된 문서를 잠근다(FOR UPDATE). 없거나 삭제되지 않았으면 빈 값. */
    Optional<DeletedDocument> lockDeleted(UUID id);

    /** 삭제 표시를 지우고 version을 올린다. {@link #lockDeleted} 뒤에 부른다. */
    void restore(UUID id, UUID actorId);

    /** 빼지 않은 줄 중 삭제되지 않은 문서의 것만 준다. 순서는 정하지 않는다. */
    List<CopySourceLine> findCopySources(Collection<UUID> lineIds);
}
