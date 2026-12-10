package kr.co.unipoint.asset.cost.application;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.cost.domain.LinePriceBasis;
import kr.co.unipoint.asset.cost.domain.LinePrices;
import kr.co.unipoint.asset.cost.domain.LinePrices.PricedLine;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.project.api.LinePriceLocks;
import org.springframework.stereotype.Component;

/** {@link LinePriceLocks} 구현. 본 달을 공유 잠금한다({@link PeriodClosings#lockClosed}). */
@Component
class CostLinePriceLocks implements LinePriceLocks {

    private final LinePrices prices;
    private final PeriodClosings closings;

    CostLinePriceLocks(LinePrices prices, PeriodClosings closings) {
        this.prices = prices;
        this.closings = closings;
    }

    @Override
    public Set<UUID> lockedLines(UUID documentId) {
        Set<UUID> locked = new HashSet<>();
        for (PricedLine line : prices.pricedLines(documentId)) {
            if (closed(line.attributedOn())) {
                locked.add(line.tradeLineId());
            }
        }
        return locked;
    }

    @Override
    public boolean documentDateLocked(UUID documentId, LocalDate newDate) {
        List<PricedLine> byDocumentDate = prices.pricedLines(documentId).stream()
                .filter(line -> line.basis() == LinePriceBasis.DOCUMENT_DATE)
                .toList();
        if (byDocumentDate.isEmpty()) {
            return false;
        }
        return closed(byDocumentDate.getFirst().attributedOn()) || closed(newDate);
    }

    private boolean closed(LocalDate date) {
        return date != null && closings.lockClosed(YearMonth.from(date));
    }
}
