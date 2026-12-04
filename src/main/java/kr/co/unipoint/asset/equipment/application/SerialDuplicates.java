package kr.co.unipoint.asset.equipment.application;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.ProductSerial;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** 같은 제품에 같은 시리얼은 하나뿐이다(INV-17). 입고 취소된 장비는 보지 않는다(들어온 적이 없는 기록). 장비를 만들거나 시리얼을 고칠 때 미리 보고, 동시 요청은 DB 유니크 인덱스가 막은 것을 같은 오류로 바꾼다. */
@Component
class SerialDuplicates {

    private static final String SERIAL_UNIQUE = "ux_equipment_product_serial";

    private final EquipmentRepository equipment;

    SerialDuplicates(EquipmentRepository equipment) {
        this.equipment = equipment;
    }

    /**
     * 요청 안에서 겹치거나 같은 제품에 이미 있는 시리얼이면 400 {@code SERIAL_DUPLICATE}({@code details.serialNos}). 시리얼이 null(미확인)인 것은 보지
     * 않는다.
     */
    void check(List<ProductSerial> requested) {
        Set<ProductSerial> seen = new HashSet<>();
        Set<String> duplicates = new LinkedHashSet<>();
        for (ProductSerial s : requested) {
            if (s.serialNo() != null && !seen.add(s)) {
                duplicates.add(s.serialNo());
            }
        }
        if (duplicates.isEmpty() && !seen.isEmpty()) {
            List<ProductSerial> existing = equipment.existingSerials(
                    seen.stream().map(ProductSerial::productId).collect(Collectors.toSet()),
                    seen.stream().map(ProductSerial::serialNo).collect(Collectors.toSet()));
            existing.stream()
                    .filter(seen::contains)
                    .map(ProductSerial::serialNo)
                    .forEach(duplicates::add);
        }
        if (!duplicates.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.SERIAL_DUPLICATE, null, "INV-17", Map.of("serialNos", List.copyOf(duplicates)));
        }
    }

    /** 저장한다. 미리 본 뒤 다른 요청이 같은 시리얼을 먼저 넣었으면 {@code SERIAL_DUPLICATE}. */
    <T> T save(Supplier<T> work) {
        try {
            return work.get();
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(SERIAL_UNIQUE)) {
                throw new BusinessException(ErrorCode.SERIAL_DUPLICATE, null, "INV-17", null);
            }
            throw e;
        }
    }
}
