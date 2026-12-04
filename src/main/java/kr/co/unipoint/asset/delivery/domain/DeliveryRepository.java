package kr.co.unipoint.asset.delivery.domain;

/** 납품 회차 저장소. 구현은 {@code infrastructure/persistence}. */
public interface DeliveryRepository {

    Delivery saveAndFlush(Delivery delivery);

    /** 납품 번호 {@code DL-납품일-번호}의 번호. 시퀀스 {@code delivery.sq_deliveries_no}. */
    long nextNumber();
}
