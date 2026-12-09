package kr.co.unipoint.asset.product.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 구성 묶음 화면 조회. 구현은 {@code infrastructure/persistence}. 삭제된 묶음은 없다고 본다. */
public interface BundleQueries {

    Page<BundleView> findPage(BundleFilter filter, Pageable pageable);

    Optional<BundleView> findById(UUID id);
}
