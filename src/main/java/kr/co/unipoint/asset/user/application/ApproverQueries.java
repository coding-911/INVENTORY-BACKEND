package kr.co.unipoint.asset.user.application;

import java.util.List;

/** 승인자 목록 읽기. */
public interface ApproverQueries {

    /** 이름순. 사람 수가 적어 페이지로 나누지 않는다. */
    List<ApproverView> findAll();
}
