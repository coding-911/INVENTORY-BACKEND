package kr.co.unipoint.asset.product.domain;

import java.util.Optional;
import java.util.UUID;

/** 구성 묶음 저장소. 구현은 {@code infrastructure/persistence}. */
public interface BundleRepository {

    /** 삭제된 묶음까지 본다. */
    boolean existsByBundleCode(String bundleCode);

    /** 삭제된 것은 없다고 본다. 행을 잠근다(PESSIMISTIC_WRITE). */
    Optional<Bundle> findForUpdate(UUID id);

    Bundle saveAndFlush(Bundle bundle);
}
