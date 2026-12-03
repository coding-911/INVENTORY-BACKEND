package kr.co.unipoint.asset.warehouse.domain;

import java.util.Optional;
import java.util.UUID;

/** 위치 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LocationRepository {

    /** 삭제된 것은 없다고 본다. */
    Optional<Location> findById(UUID id);

    /** 삭제된 위치까지 본다. */
    boolean existsByCode(String locationCode);

    /** 이 거래처를 상대 업체로 가리키는 위치가 있는지. 삭제된 위치는 세지 않는다. */
    boolean existsByPartner(UUID partnerId);

    Location saveAndFlush(Location location);
}
