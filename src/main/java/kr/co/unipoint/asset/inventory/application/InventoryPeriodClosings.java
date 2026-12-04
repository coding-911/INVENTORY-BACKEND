package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.util.Optional;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.inventory.domain.InventoryRecords;
import org.springframework.stereotype.Component;

/** {@link PeriodClosings} 구현. */
@Component
class InventoryPeriodClosings implements PeriodClosings {

    private final InventoryRecords records;

    InventoryPeriodClosings(InventoryRecords records) {
        this.records = records;
    }

    @Override
    public boolean anyClosed() {
        return records.anyClosed();
    }

    @Override
    public Optional<LocalDate> lockCutoverDate() {
        return records.lockCutoverDate();
    }
}
