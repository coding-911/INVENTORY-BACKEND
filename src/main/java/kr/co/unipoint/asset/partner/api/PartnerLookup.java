package kr.co.unipoint.asset.partner.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 다른 모듈이 거래처를 가리킬 때 쓰는 조회. 다른 모듈은 partner 스키마를 SQL로 읽지 않는다. 구현은 partner. */
public interface PartnerLookup {

    /** 거래처 id → 이름. 삭제된 거래처의 이름도 준다(지난 기록을 보여 주기 위해). 없는 id는 결과에 없다. */
    Map<UUID, String> namesOf(Collection<UUID> ids);

    /**
     * 거래처를 새로 가리키기 전에 부른다. 거래처 행을 공유 잠금(FOR SHARE)하고 사용 여부를 준다. 잠근 동안 거래처 삭제가 기다리므로 지워지는 거래처를 가리키게
     * 되지 않는다. 호출하는 쪽 트랜잭션 안에서 불러야 한다. 없거나 삭제됐으면 빈 값.
     */
    Optional<Boolean> lockActive(UUID id);
}
