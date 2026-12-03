package kr.co.unipoint.asset.warehouse.api;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * "이 위치를 가리키는 기록이 있나" 확인 인터페이스 (docs/dev/directory-structure.md 5절 규칙 7). 위치를 가리키는 기록을 가진 모듈(원장·현재 재고·실사는
 * inventory, 현재 위치·이력은 equipment)이 구현하고, warehouse는 구현 전부를 모아 부른다. 구현이 없는 모듈은 이력이 없는 것으로 본다.
 */
public interface LocationUsage {

    /** 주어진 위치 중 이 모듈의 기록이 가리키는 것. 위치 응답의 {@code hasHistory}, 삭제·유형·창고·상대 업체 변경 가능 여부에 쓴다(API 목록 "위치 수정"). */
    Set<UUID> withHistory(Collection<UUID> locationIds);
}
