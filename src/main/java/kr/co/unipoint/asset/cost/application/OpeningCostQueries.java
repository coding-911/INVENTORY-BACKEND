package kr.co.unipoint.asset.cost.application;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.OpeningCostKind;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 초기 재고·발주 없이 입고 단가 조회. 구현은 {@code infrastructure/persistence}. */
public interface OpeningCostQueries {

    /** 단가를 넣을 수 있는 그 종류의 원장 행. 업무 날짜·처리 번호·줄 번호 순. */
    Page<OpeningCostView> findPage(OpeningCostKind kind, OpeningCostFilter filter, Pageable pageable);

    /** 그 원장 행들. 같은 순서. */
    List<OpeningCostView> findByIds(OpeningCostKind kind, Collection<UUID> ledgerEntryIds);
}
