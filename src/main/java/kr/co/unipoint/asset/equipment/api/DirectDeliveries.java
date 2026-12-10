package kr.co.unipoint.asset.equipment.api;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * 현장 직납과 그 취소가 장비에 하는 일 (WH-08, docs/dev/directory-structure.md 5절 규칙 3). 직납은 창고를 거치지 않아 inventory를 부르지 않고 delivery가
 * 직접 부른다. 구현은 equipment. 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface DirectDeliveries {

    /**
     * 시리얼 겹침을 본 뒤({@code SERIAL_DUPLICATE}, INV-17) 납품 완료 장비를 만든다. 소유는 자사(차입 직납이면 빌려준 업체), 납품처·프로젝트를 기록하고 이력 {@code DIRECT_DELIVERY}를
     * 남긴다(출처 = 납품 회차).
     *
     * @return 만든 장비 id. 요청 순서와 같다
     */
    List<UUID> deliver(List<DirectSerial> serials, Delivered delivered, UUID actorId);

    /**
     * 직납 취소. 장비를 잠그고, 납품 완료가 아닌 장비가 있으면 400 {@code REVERSAL_NOT_ALLOWED}({@code details.reason} {@code
     * EQUIPMENT_CHANGED}, {@code equipmentIds}). 아니면 받은 적이 없는 기록으로 끝내고(입고 취소, 시리얼 겹침에서 빠짐) 이력 {@code
     * DIRECT_DELIVERY_CANCELLED}를 남긴다.
     *
     * @param businessDate 원래 납품일
     */
    void cancel(Collection<UUID> equipmentIds, LocalDate businessDate, UUID deliveryId, String reason, UUID actorId);

    /**
     * @param serialNo 미확인이면 null
     * @param lenderId 차입 직납이면 빌려준 업체(장비 소유), 아니면 null
     */
    record DirectSerial(UUID productId, String serialNo, UUID lenderId) {}

    /** @param customerId 납품처(매출 문서 거래처) */
    record Delivered(UUID deliveryId, UUID projectId, UUID customerId, LocalDate deliveryDate) {}
}
