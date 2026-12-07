package kr.co.unipoint.asset.warehouse.api;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 재고 처리가 위치를 가리킬 때 쓰는 조회 (docs/dev/directory-structure.md 5절 규칙 7: 업무 검사·잠금은 그 모듈의 api로). 구현은 warehouse. */
public interface LocationLookup {

    /**
     * 위치 행을 id 순서로 공유 잠금(FOR SHARE)하고 처리에 필요한 값을 준다. 잠근 동안 위치의 삭제·유형 변경이 기다린다. 호출하는 쪽 트랜잭션 안에서 불러야
     * 한다. 없거나 삭제된 id는 결과에 없다.
     */
    Map<UUID, LocationSnapshot> lockForStock(Collection<UUID> ids);

    /** 창고 행을 id 순서로 공유 잠금(FOR SHARE)하고 있는(삭제되지 않은) 창고 id를 준다. 실사 범위를 창고로 고를 때 쓴다. */
    Set<UUID> lockWarehouses(Collection<UUID> ids);
}
