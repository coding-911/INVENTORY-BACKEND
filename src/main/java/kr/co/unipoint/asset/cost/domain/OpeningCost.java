package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 초기 재고·발주 없이 입고 단가 ({@code cost.opening_costs}, #81·CO4). 비우면 행을 지운다(#92).
 *
 * @param note 평가 근거
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때만
 * @param version 저장된 행의 version. 새 단가는 0
 */
public record OpeningCost(
        UUID ledgerEntryId,
        PriceTerms terms,
        String note,
        OpeningCostBasis basis,
        LocalDate attributionDate,
        int version) {}
