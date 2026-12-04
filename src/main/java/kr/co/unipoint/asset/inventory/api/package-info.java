/**
 * 다른 모듈이 쓰는 inventory의 공개 영역: 재고 상태·소유 구분, 월 마감 여부·기준일({@link kr.co.unipoint.asset.inventory.api.PeriodClosings}),
 * 업무 모듈이 재고를 움직이는 처리({@link kr.co.unipoint.asset.inventory.api.InventoryCommands}), 시리얼 장비를 맡는 모듈이 구현하는
 * 인터페이스({@link kr.co.unipoint.asset.inventory.api.SerialEquipments}). 처리 결과 응답은 {@code web.response}의 공개 영역이다.
 */
@NamedInterface("api")
package kr.co.unipoint.asset.inventory.api;

import org.springframework.modulith.NamedInterface;
