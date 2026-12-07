package kr.co.unipoint.asset.user.application;

import java.util.List;

/** 다른 화면이 사람을 고를 때 쓰는 목록. 이름순이고, 사람 수가 적어 페이지로 나누지 않는다. */
public interface UserOptionQueries {

    /** {@code APPROVE}가 있는 사용 중인 계정. */
    List<UserOption> approvers();

    /** {@code STOCK_OPERATE}가 있는 사용 중인 계정. */
    List<UserOption> stockOperators();
}
