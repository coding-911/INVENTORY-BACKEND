package kr.co.unipoint.asset.equipment.domain;

/** 보증 시작 기준 (#95, ISS-3). 넣지 않으면 납품일. */
public enum WarrantyBasis {
    DELIVERY,
    MANUFACTURER,
    PURCHASE,
    MANUAL
}
