package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.inventory.domain.ClosingRecords;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import org.springframework.stereotype.Component;

/** {@link PeriodClosings} 구현. */
@Component
class InventoryPeriodClosings implements PeriodClosings {

    private final InventoryRecords records;
    private final ClosingRecords closings;

    InventoryPeriodClosings(InventoryRecords records, ClosingRecords closings) {
        this.records = records;
        this.closings = closings;
    }

    @Override
    public boolean anyClosed() {
        return records.anyClosed();
    }

    @Override
    public Optional<LocalDate> lockCutoverDate() {
        return records.lockCutoverDate();
    }

    @Override
    public boolean lockClosed(YearMonth period) {
        return closings.lockForPosting(period);
    }
}
