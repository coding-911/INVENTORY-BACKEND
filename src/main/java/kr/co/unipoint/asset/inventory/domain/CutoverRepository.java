package kr.co.unipoint.asset.inventory.domain;

import java.util.Optional;

/** 기준일 저장소. 행은 마이그레이션이 하나 넣어 두었다. 구현은 {@code infrastructure/persistence}. */
public interface CutoverRepository {

    /** 고치기 전에 행을 잠그고 불러온다(FOR UPDATE). 초기 재고가 기준일을 공유 잠금하므로 둘이 겹치지 않는다. */
    Optional<Cutover> findForUpdate();

    Cutover saveAndFlush(Cutover cutover);
}
