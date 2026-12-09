package kr.co.unipoint.asset.delivery.domain;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** 고객 반품이 돌려받을 납품 품목 찾기. 구현은 {@code infrastructure/persistence}. 잠그지 않는다(회차를 잠근 뒤 다시 본다). */
public interface ReturnTargets {

    /**
     * 시리얼 장비마다 지금 납품처·프로젝트와 돌려받을 납품 품목. 품목은 그 장비를 그 프로젝트·납품처에 납품한 확정 회차의 아직 다 돌려받지 않은 품목이다. 교체해 주기로
     * 준 장비는 자기 품목이 없으므로 원래 장비(교체 연결을 거슬러)의 품목을 쓴다. 기준일 이전 납품 장비처럼 품목이 없으면 품목 칸이 null. 없는 장비는 결과에 없다.
     */
    Map<UUID, Target> forEquipment(Collection<UUID> equipmentIds);

    /** 납품 품목 → 그 회차 id. 없는 품목은 결과에 없다. */
    Map<UUID, UUID> deliveriesOf(Collection<UUID> deliveryLineIds);

    /**
     * @param deliveryLineId 돌려받을 납품 품목. 없으면 null
     * @param deliveryId 그 회차. 없으면 null
     */
    record Target(
            UUID equipmentId, UUID productId, UUID projectId, UUID customerId, UUID deliveryLineId, UUID deliveryId) {}
}
