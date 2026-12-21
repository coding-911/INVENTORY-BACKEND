package kr.co.unipoint.asset.project.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.TransactionSourceLabels;
import org.springframework.stereotype.Component;

/** 입고·출고·공급사 반품처럼 거래 문서가 출처인 처리의 출처 이름(문서 번호). */
@Component
class TradeDocumentSourceLabels implements TransactionSourceLabels {

    private final TradeDocumentQueries queries;

    TradeDocumentSourceLabels(TradeDocumentQueries queries) {
        this.queries = queries;
    }

    @Override
    public String sourceType() {
        return "TRADE_DOCUMENT";
    }

    @Override
    public Map<UUID, String> labels(Collection<UUID> sourceIds) {
        return sourceIds.isEmpty() ? Map.of() : queries.documentNos(sourceIds);
    }
}
