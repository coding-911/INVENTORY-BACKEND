package kr.co.unipoint.asset.delivery.application;

import java.util.Optional;
import java.util.UUID;

/** 납품 회차 조회. 구현은 {@code infrastructure/persistence}(JdbcClient). */
public interface DeliveryQueries {

    /** 품목을 줄 번호 순으로 넣는다. */
    Optional<DeliveryView> find(UUID id);
}
