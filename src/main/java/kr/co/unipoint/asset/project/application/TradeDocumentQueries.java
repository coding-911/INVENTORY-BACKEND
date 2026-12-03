package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 거래 문서 화면 조회. 구현은 {@code infrastructure/persistence}. */
public interface TradeDocumentQueries {

    /** 삭제된 문서는 빼고 준다. {@code lines}는 null로 채운다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<TradeDocumentView> findPage(TradeDocumentFilter filter, Pageable pageable);

    /** 삭제된 문서도 준다. {@code lines}는 null로 채운다. */
    Optional<TradeDocumentView> findById(UUID id);

    /** 줄 번호 순. */
    List<TradeLineView> findLines(UUID documentId);
}
