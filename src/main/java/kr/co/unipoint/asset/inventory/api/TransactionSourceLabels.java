package kr.co.unipoint.asset.inventory.api;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * 처리 묶음 출처의 사람이 읽는 이름(처리 이력의 "출처" 열). inventory는 업무 모듈을 모르므로 출처 기록을 가진 모듈이 구현한다(규칙 7). 처리 목록 한 쪽의 출처를 종류마다
 * 한 번에 묻는다.
 */
public interface TransactionSourceLabels {

    /** 이 구현이 맡는 출처 종류(예: {@code TRADE_DOCUMENT}). */
    String sourceType();

    /** 출처 id → 이름. 이름이 없거나 못 찾은 id는 빼도 된다. */
    Map<UUID, String> labels(Collection<UUID> sourceIds);
}
