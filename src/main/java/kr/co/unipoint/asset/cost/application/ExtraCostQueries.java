package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 부대비용 조회. 구현은 {@code infrastructure/persistence}. */
public interface ExtraCostQueries {

    /** 삭제되지 않은 부대비용. 비용 발생일이 늦은 것부터. */
    ExtraCostPage findPage(ExtraCostFilter filter, Pageable pageable);

    /** 삭제되지 않은 부대비용 하나. */
    Optional<ExtraCostView> findById(UUID id);

    /** @param totalKrw 조건에 맞는 비용 전체(모든 페이지)의 원화 합계 */
    record ExtraCostPage(Page<ExtraCostView> page, BigDecimal totalKrw) {}
}
