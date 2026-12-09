package kr.co.unipoint.asset.product.application;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.product.domain.Bundle;
import kr.co.unipoint.asset.product.domain.BundleComponent;
import kr.co.unipoint.asset.product.domain.BundleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 구성 묶음 목록·상세·만들기·수정·삭제 (API 목록 "구성 묶음 …"). 조회는 로그인한 누구나, 나머지는 {@code MASTER_MANAGE}(컨트롤러가 본다). 구성비는
 * 권한자가 넣는 값이다(#90). 구성품이 없는 묶음도 저장할 수 있다(구성비 확정 전, ISS-6). 납품은 구성품이 있는 사용 중 묶음으로만 한다.
 */
@Service
public class BundleService {

    private static final String CODE_UNIQUE = "ux_bundles_bundle_code";

    private final BundleRepository bundles;
    private final BundleQueries queries;
    private final BundleUsages usages;
    private final ProductLookup products;

    BundleService(BundleRepository bundles, BundleQueries queries, BundleUsages usages, ProductLookup products) {
        this.bundles = bundles;
        this.queries = queries;
        this.usages = usages;
        this.products = products;
    }

    /** 이력 여부는 한 페이지의 id를 한 번에 묻는다. */
    @Transactional(readOnly = true)
    public Page<BundleView> list(BundleFilter filter, Pageable pageable) {
        Page<BundleView> page = queries.findPage(filter, pageable);
        Set<UUID> withHistory = usages.withHistory(
                page.getContent().stream().map(BundleView::id).toList());
        return page.map(view -> view.withHasHistory(withHistory.contains(view.id())));
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public BundleView get(UUID id) {
        return read(id);
    }

    /**
     * 사용 중으로 만든다. 검사 순서: 구성품(같은 제품 두 줄 {@code BUNDLE_COMPONENT_DUPLICATE}, 없거나 삭제된 제품·사용 중지된 제품 400 {@code
     * VALIDATION_FAILED}) → 코드 겹침(삭제된 묶음 포함, {@code BUNDLE_CODE_DUPLICATE}). 구성품 행을 공유 잠금해 만드는 사이에 제품이 지워지거나 사용
     * 중지되지 않게 한다.
     */
    @Transactional
    public BundleView create(BundleFields fields, UUID actorId) {
        List<BundleComponent> components = components(fields.components(), Set.of());
        if (bundles.existsByBundleCode(fields.bundleCode())) {
            throw new BusinessException(ErrorCode.BUNDLE_CODE_DUPLICATE);
        }
        Bundle bundle = Bundle.create(fields.bundleCode(), fields.bundleName(), fields.note(), components, actorId);
        save(bundle);
        return read(bundle.id());
    }

    /**
     * 보낸 항목만 바꾼다. 검사 순서: 없음 404 → version → 구성품(만들기와 같다. 다만 이미 들어 있던 제품은 사용 중지돼도 그대로 둘 수 있다) → 코드 겹침. 구성을
     * 바꿔도 지난 납품 회차는 그대로다(#90).
     */
    @Transactional
    public BundleView update(UUID id, int version, BundleFields fields, UUID actorId) {
        Bundle bundle = bundles.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        bundle.checkVersion(version);
        List<BundleComponent> components = null;
        if (fields.components() != null) {
            Set<UUID> current = new HashSet<>();
            bundle.components().forEach(c -> current.add(c.productId()));
            components = components(fields.components(), current);
        }
        if (fields.bundleCode() != null
                && !fields.bundleCode().equals(bundle.bundleCode())
                && bundles.existsByBundleCode(fields.bundleCode())) {
            throw new BusinessException(ErrorCode.BUNDLE_CODE_DUPLICATE);
        }
        bundle.change(fields.bundleCode(), fields.bundleName(), fields.note(), fields.active(), components, actorId);
        save(bundle);
        return read(id);
    }

    /**
     * 납품에 쓴 적이 없는 묶음만 소프트 삭제한다. 검사 순서: 없음 404 → version → 이력({@code BUNDLE_HAS_HISTORY}, 사용 중지로 대신). 행을 잠근 뒤
     * 보므로 함께 들어오는 묶음 납품(묶음 행 공유 잠금)과 겹치지 않는다. 코드는 다시 쓸 수 없다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Bundle bundle = bundles.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        bundle.checkVersion(version);
        if (usages.hasHistory(id)) {
            throw new BusinessException(ErrorCode.BUNDLE_HAS_HISTORY);
        }
        bundle.delete(actorId);
        bundles.saveAndFlush(bundle);
    }

    /**
     * @param current 이미 이 묶음에 들어 있는 제품. 사용 중지돼도 그대로 둘 수 있다
     */
    private List<BundleComponent> components(List<BundleFields.Component> requested, Set<UUID> current) {
        Set<UUID> seen = new HashSet<>();
        for (BundleFields.Component component : requested) {
            if (!seen.add(component.productId())) {
                throw new BusinessException(
                        ErrorCode.BUNDLE_COMPONENT_DUPLICATE, null, null, Map.of("productId", component.productId()));
            }
        }
        Map<UUID, ProductSnapshot> found = products.lockForStock(seen);
        for (int i = 0; i < requested.size(); i++) {
            UUID productId = requested.get(i).productId();
            ProductSnapshot product = found.get(productId);
            String field = "components[" + i + "].productId";
            if (product == null) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "없는 제품입니다");
            }
            if (!product.active() && !current.contains(productId)) {
                throw BusinessException.invalidField(field, "INACTIVE", "사용 중지된 제품입니다");
            }
        }
        return requested.stream()
                .map(c -> new BundleComponent(c.productId(), c.quantityPerSet()))
                .toList();
    }

    private BundleView read(UUID id) {
        BundleView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withHasHistory(usages.hasHistory(id));
    }

    /** 동시에 같은 코드로 만들거나 바꾸면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. */
    private void save(Bundle bundle) {
        try {
            bundles.saveAndFlush(bundle);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.BUNDLE_CODE_DUPLICATE);
            }
            throw e;
        }
    }
}
