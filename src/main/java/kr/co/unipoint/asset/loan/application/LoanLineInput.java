package kr.co.unipoint.asset.loan.application;

import java.util.UUID;
import kr.co.unipoint.asset.loan.domain.LoanLineFields;

/**
 * 수정할 때의 대차 품목 하나.
 *
 * @param id 기존 줄. 새 줄이면 null
 */
public record LoanLineInput(UUID id, LoanLineFields fields) {}
