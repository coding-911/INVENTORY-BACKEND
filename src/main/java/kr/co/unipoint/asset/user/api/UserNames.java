package kr.co.unipoint.asset.user.api;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** 기록에 남은 사람 id → 이름. 변경 이력의 {@code changedBy{id, name}}처럼 다른 모듈이 사람 이름을 보일 때 쓴다. 구현은 user. */
public interface UserNames {

    /** 삭제된 계정의 이름도 준다(지난 기록을 보여 주기 위해). 없는 id는 결과에 없다. */
    Map<UUID, String> namesOf(Collection<UUID> ids);
}
