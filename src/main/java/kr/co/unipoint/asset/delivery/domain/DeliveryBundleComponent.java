package kr.co.unipoint.asset.delivery.domain;

import jakarta.persistence.Embeddable;
import java.util.UUID;

/** 구성 묶음 납품 때의 구성품과 세트당 수량 ({@code delivery.delivery_bundle_components}, #90). */
@Embeddable
public record DeliveryBundleComponent(UUID productId, int quantityPerSet) {}
