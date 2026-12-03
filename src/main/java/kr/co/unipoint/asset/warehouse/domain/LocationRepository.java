package kr.co.unipoint.asset.warehouse.domain;

import java.util.Optional;
import java.util.UUID;

/** 위치 저장소. 구현은 {@code infrastructure/persistence}. */
public interface LocationRepository {

    /** 삭제된 것은 없다고 본다. */
    Optional<Location> findById(UUID id);

    /** 고치기 전에 행을 잠그고 불러온다(FOR UPDATE). 재고 처리가 위치를 공유 잠금하므로 이력을 본 뒤 바꾸는 사이에 첫 처리가 끼어들지 않는다. */
    Optional<Location> findForUpdate(UUID id);

    /** 삭제된 위치까지 본다. */
    boolean existsByCode(String locationCode);

    /** 이 거래처를 상대 업체로 가리키는 위치가 있는지. 삭제된 위치는 세지 않는다. */
    boolean existsByPartner(UUID partnerId);

    Location saveAndFlush(Location location);
}
