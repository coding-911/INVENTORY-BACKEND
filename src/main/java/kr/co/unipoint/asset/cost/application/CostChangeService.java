package kr.co.unipoint.asset.cost.application;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 금액 변경 이력 (API 목록 "금액 변경 이력", #91·INV-83). 권한은 컨트롤러가 본다. */
@Service
public class CostChangeService {

    private final CostChangeQueries queries;

    CostChangeService(CostChangeQueries queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public Page<CostChangeView> list(CostChangeFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }
}
