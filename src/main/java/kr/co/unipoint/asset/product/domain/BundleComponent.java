package kr.co.unipoint.asset.product.domain;

import jakarta.persistence.Embeddable;
import java.util.UUID;

/** 구성 묶음 1세트에 들어가는 구성품과 수량 ({@code product.bundle_components}). */
@Embeddable
public record BundleComponent(UUID productId, int quantityPerSet) {}
