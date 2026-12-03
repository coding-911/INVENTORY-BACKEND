package kr.co.unipoint.asset.partner.domain;

import java.util.Optional;
import java.util.UUID;

/** 거래처 저장소. 구현은 {@code infrastructure/persistence}. */
public interface PartnerRepository {

    /** 삭제된 것은 없다고 본다. */
    Optional<Partner> findById(UUID id);

    /**
     * 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). 담당자를 더하거나 고칠 때 잡아 주 담당자가 둘이 되지 않게 하고, 지워지는 거래처에 담당자가 붙지
     * 않게 한다.
     */
    Optional<Partner> findForUpdate(UUID id);

    Partner saveAndFlush(Partner partner);
}
