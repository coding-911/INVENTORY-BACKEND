/**
 * 다른 모듈이 쓰는 project의 공개 영역: 발주 입고·창고 출고가 문서 품목을 잠그고 처리 수량을 올리는 일({@link
 * kr.co.unipoint.asset.project.api.TradeFulfillments}), 품목에 걸린 배정을 묻는 일(allocation이 구현, {@link
 * kr.co.unipoint.asset.project.api.TradeLineAllocations}), 프로젝트·문서 확인({@link kr.co.unipoint.asset.project.api.ProjectLookup}).
 */
@NamedInterface("api")
package kr.co.unipoint.asset.project.api;

import org.springframework.modulith.NamedInterface;
