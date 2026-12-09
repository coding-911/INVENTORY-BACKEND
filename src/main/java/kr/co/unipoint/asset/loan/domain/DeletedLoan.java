package kr.co.unipoint.asset.loan.domain;

/** 복구할 삭제된 대차 문서. 삭제된 행은 엔티티로 읽지 않아 필요한 값만 받는다. */
public record DeletedLoan(int version) {}
