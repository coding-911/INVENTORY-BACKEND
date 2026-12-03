/**
 * 다른 모듈이 쓰는 inventory의 공개 영역: 재고 상태·소유 구분, 월 마감 여부({@link kr.co.unipoint.asset.inventory.api.PeriodClosings}), 시리얼
 * 장비를 맡는 모듈이 구현하는 인터페이스({@link kr.co.unipoint.asset.inventory.api.SerialEquipments}).
 */
@NamedInterface("api")
package kr.co.unipoint.asset.inventory.api;

import org.springframework.modulith.NamedInterface;
