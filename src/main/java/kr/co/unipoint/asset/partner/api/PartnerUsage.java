package kr.co.unipoint.asset.partner.api;

import java.util.UUID;

/**
 * "이 거래처를 가리키는 기록이 있나" 확인 인터페이스 (docs/dev/directory-structure.md 5절 규칙 7). 거래처를 가리키는 기록을 가진 모듈(위치·프로젝트·거래
 * 문서·대차 문서·원장·장비·납품)이 구현하고, partner는 구현 전부를 모아 부른다. 구현이 없는 모듈은 이력이 없는 것으로 본다.
 */
public interface PartnerUsage {

    /** 이 모듈의 기록이 거래처를 가리키는지. 거래처 삭제 가능 여부에 쓴다(API 목록 "거래처 삭제"). 삭제된 거래 문서·대차 문서는 세지 않는다(INV-79). */
    boolean hasHistory(UUID partnerId);
}
