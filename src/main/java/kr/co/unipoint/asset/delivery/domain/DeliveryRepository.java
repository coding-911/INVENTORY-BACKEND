package kr.co.unipoint.asset.delivery.domain;

import java.util.Optional;
import java.util.UUID;

/** 납품 회차 저장소. 구현은 {@code infrastructure/persistence}. */
public interface DeliveryRepository {

    Delivery saveAndFlush(Delivery delivery);

    /** 납품 번호 {@code DL-납품일-번호}의 번호. 시퀀스 {@code delivery.sq_deliveries_no}. */
    long nextNumber();

    /** 행을 잠근다(PESSIMISTIC_WRITE). 없으면 빈 값. */
    Optional<Delivery> findForUpdate(UUID id);

    /** 이 출고 처리로 만든 회차. */
    Optional<Delivery> findByTransactionId(UUID transactionId);
}
