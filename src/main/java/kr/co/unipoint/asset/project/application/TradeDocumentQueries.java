package kr.co.unipoint.asset.project.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 거래 문서 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface TradeDocumentQueries {

    /** 문서 id → 문서 번호. 삭제된 문서도 주고, 번호가 없는 문서는 뺀다(처리 이력의 출처). */
    Map<UUID, String> documentNos(Collection<UUID> ids);

    /** {@code filter.deleted()}에 따라 삭제된 문서만 또는 삭제되지 않은 문서만 준다. {@code lines}는 null로 채운다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<TradeDocumentView> findPage(TradeDocumentFilter filter, Pageable pageable);

    /** 삭제된 문서도 준다. {@code lines}는 null로 채운다. */
    Optional<TradeDocumentView> findById(UUID id);

    /** 줄 번호 순. */
    List<TradeLineView> findLines(UUID documentId);

    /** 여러 문서의 품목을 한 번에(거래 문서 품목 내보내기). 문서 id → 줄 번호 순 품목. 품목이 없는 문서는 빠진다. */
    Map<UUID, List<TradeLineView>> findLinesByDocument(Collection<UUID> documentIds);

    /**
     * 프로젝트의 매입·매출 비교에 넣을 품목. 취소·삭제된 문서와 뺀 줄은 빼고, Item Code → 문서번호 → 줄 번호 순으로 준다.
     *
     * @param purchaseDocumentId 주면 매입 쪽은 이 문서만
     * @param salesDocumentId 주면 매출 쪽은 이 문서만
     */
    List<ComparisonSourceLine> findComparisonLines(UUID projectId, UUID purchaseDocumentId, UUID salesDocumentId);
}
