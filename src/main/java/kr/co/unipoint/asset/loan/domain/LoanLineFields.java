package kr.co.unipoint.asset.loan.domain;

import java.util.UUID;

/** 대차 품목 하나의 입력. 장비는 움직일 때(차입 받기·대여 출고) 정한다. */
public record LoanLineFields(UUID productId, int quantity, String note) {}
