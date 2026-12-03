package kr.co.unipoint.asset.project.web.response;

import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.project.application.Refs.PartnerRef;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/** 프로젝트 상세의 거래 문서 한 줄. */
public record ProjectDocumentResponse(
        UUID id,
        TradeType tradeType,
        PartnerRef partner,
        String documentNo,
        LocalDate documentDate,
        TradeDocumentStatus status) {}
