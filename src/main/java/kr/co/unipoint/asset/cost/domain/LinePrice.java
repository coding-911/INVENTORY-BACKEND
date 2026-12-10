package kr.co.unipoint.asset.cost.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 거래 품목 단가 ({@code cost.line_prices}). 비우면 행을 지운다(#92).
 *
 * @param attributionDate 귀속 기준이 {@code MANUAL}일 때만
 * @param version 저장된 행의 version. 새 단가는 0
 */
public record LinePrice(
        UUID tradeLineId,
        PriceTerms terms,
        TaxType taxType,
        LinePriceBasis basis,
        LocalDate attributionDate,
        int version) {}
