package kr.co.unipoint.asset.project.domain;

/** 프로젝트 코드 매기기. 구현은 {@code infrastructure/persistence}. */
public interface ProjectCodes {

    /**
     * 그 해의 다음 프로젝트 코드 {@code P-연도-일련번호 6자리}(#97). 트랜잭션 자문 잠금을 잡은 뒤 그 해 최대값 + 1(삭제된 것 포함)을 주므로 동시에 만들어도
     * 겹치지 않는다. 잠금은 트랜잭션이 끝날 때 풀린다. 호출하는 쪽 트랜잭션 안에서 불러야 한다.
     */
    String next(int year);
}
