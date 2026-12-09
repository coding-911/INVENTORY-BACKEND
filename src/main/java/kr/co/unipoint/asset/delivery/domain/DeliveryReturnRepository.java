package kr.co.unipoint.asset.delivery.domain;

import java.util.List;
import java.util.UUID;

/** 고객 반품 기록 저장소. 구현은 {@code infrastructure/persistence}. */
public interface DeliveryReturnRepository {

    <S extends DeliveryReturn> List<S> saveAllAndFlush(Iterable<S> returns);

    /** 이 고객 반품 처리로 만든, 취소되지 않은 기록. */
    List<DeliveryReturn> findByTransactionIdAndCancelledAtIsNull(UUID transactionId);
}
