package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import kr.co.unipoint.asset.inventory.api.BusinessDates;
import org.springframework.stereotype.Component;

/** {@link BusinessDates} 구현. 원장 처리와 같은 검사·잠금({@link StockLedger#checkDate})을 쓴다. */
@Component
class LedgerBusinessDates implements BusinessDates {

    private final StockLedger ledger;

    LedgerBusinessDates(StockLedger ledger) {
        this.ledger = ledger;
    }

    @Override
    public void checkPosting(LocalDate businessDate, boolean canCorrectRecords) {
        ledger.checkDate(businessDate, canCorrectRecords);
    }
}
