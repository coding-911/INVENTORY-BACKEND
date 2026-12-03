package kr.co.unipoint.asset.project.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 거래 문서 머리. 수정에서 null은 그대로 둔다. 문서번호·메모는 빈 문자열이면 비운다(API 명세서 1.9).
 *
 * @param documentNo 거래처가 매긴 번호
 */
public record TradeDocumentFields(
        UUID projectId, UUID partnerId, String documentNo, LocalDate documentDate, String note) {}
