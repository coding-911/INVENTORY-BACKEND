package kr.co.unipoint.asset.equipment.domain;

import java.time.LocalDate;
import java.util.UUID;

/** 만료 알림을 아직 보내지 않은, 만료가 가까운 보증(#95). 알림 문구에 쓸 제품·시리얼을 함께 둔다. */
public record ExpiringWarranty(
        UUID warrantyId, UUID equipmentId, String itemCode, String serialNo, LocalDate endDate) {}
