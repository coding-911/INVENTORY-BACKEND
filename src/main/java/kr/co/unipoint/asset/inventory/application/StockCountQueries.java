package kr.co.unipoint.asset.inventory.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 실사 읽기. 구현은 {@code infrastructure/persistence}. */
public interface StockCountQueries {

    /** 품목 없이(범위는 포함) 준다. */
    Page<StockCountView> find(StockCountFilter filter, Pageable pageable);

    /** 범위·품목·시리얼 대조를 넣어 준다. */
    Optional<StockCountView> findOne(UUID id);
}
