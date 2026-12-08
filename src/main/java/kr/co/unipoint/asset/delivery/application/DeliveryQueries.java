package kr.co.unipoint.asset.delivery.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 납품 회차 조회. 구현은 {@code infrastructure/persistence}(JdbcClient). */
public interface DeliveryQueries {

    /** 품목(줄 번호 순)과 반품 기록을 넣는다. */
    Optional<DeliveryView> find(UUID id);

    /** 품목을 넣은 회차 한 페이지. 반품 기록은 넣지 않는다. */
    Page<DeliveryView> findPage(DeliveryFilter filter, Pageable pageable);

    /** 매출 문서의 품목별 납품 진행. 문서가 없으면 빈 줄. */
    DeliverySummary summary(UUID salesDocumentId);
}
