package kr.co.unipoint.asset.user.api;

import java.util.UUID;

/** 지워지지 않은 사용 중인 계정인지. 다른 모듈이 담당자 등을 지정할 때 확인한다(예: 실사 담당자). 구현은 user. */
public interface ActiveUsers {

    boolean isActive(UUID userId);
}
