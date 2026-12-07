package kr.co.unipoint.asset.inventory.api;

import java.util.UUID;

/**
 * 제품 × 소유. 보유 배정과 자사 창고 정상 재고를 맞추는 단위다(INV-35).
 *
 * @param ownerPartnerId 타사 소유면 소유 업체, 자사면 null
 */
public record OwnedProduct(UUID productId, OwnerType ownerType, UUID ownerPartnerId) {}
