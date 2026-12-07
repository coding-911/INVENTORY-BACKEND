package kr.co.unipoint.asset.user.api;

import java.util.List;
import java.util.UUID;

/** 감사 권한자. 정합성 점검 알림(INTEGRITY_ALERT)을 받는다(가이드 O5). 구현은 user. */
public interface Auditors {

    /** 지워지지 않은 사용 중인 계정 중 역할에 {@code AUDIT_VIEW}가 있는 사람. */
    List<UUID> auditorIds();
}
