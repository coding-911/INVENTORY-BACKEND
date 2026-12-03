package kr.co.unipoint.asset.equipment.domain;

import java.util.UUID;

/** 제품 안에서 겹치면 안 되는 시리얼 (INV-17). */
public record ProductSerial(UUID productId, String serialNo) {}
