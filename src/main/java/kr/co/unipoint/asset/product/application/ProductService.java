package kr.co.unipoint.asset.product.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.api.ProductOpenUsage;
import kr.co.unipoint.asset.product.domain.CategoryRepository;
import kr.co.unipoint.asset.product.domain.Product;
import kr.co.unipoint.asset.product.domain.ProductChange;
import kr.co.unipoint.asset.product.domain.ProductChangeRepository;
import kr.co.unipoint.asset.product.domain.ProductFields;
import kr.co.unipoint.asset.product.domain.ProductRepository;
import kr.co.unipoint.asset.user.api.UserNames;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 제품 목록·상세·등록·수정·삭제·사용 중지·다시 사용·변경 이력 (API 목록 "제품 …"). 권한은 컨트롤러가 본다. 이력 있는 제품의 Item Code 변경에 더
 * 필요한 {@code RECORD_CORRECT}만 여기서 본다(같은 API 안의 권한 규칙).
 */
@Service
public class ProductService {

    private static final String ITEM_CODE_UNIQUE = "ux_products_item_code";

    private final ProductRepository products;
    private final ProductChangeRepository changes;
    private final CategoryRepository categories;
    private final ProductQueries queries;
    private final ProductUsages usages;
    private final UserNames userNames;

    ProductService(
            ProductRepository products,
            ProductChangeRepository changes,
            CategoryRepository categories,
            ProductQueries queries,
            ProductUsages usages,
            UserNames userNames) {
        this.products = products;
        this.changes = changes;
        this.categories = categories;
        this.queries = queries;
        this.usages = usages;
        this.userNames = userNames;
    }

    /** 삭제된 제품은 빼고 준다. 이력 여부는 한 페이지의 id를 한 번에 묻는다. */
    @Transactional(readOnly = true)
    public Page<ProductView> list(ProductFilter filter, Pageable pageable) {
        Page<ProductView> page = queries.findPage(filter, pageable);
        Set<UUID> withHistory = usages.withHistory(
                page.getContent().stream().map(ProductView::id).toList());
        return page.map(view -> view.withHasHistory(withHistory.contains(view.id())));
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public ProductView get(UUID id) {
        return read(id);
    }

    /**
     * 사용 중으로 등록한다. 검사 순서: 품목군(없거나 삭제됐으면 400 {@code VALIDATION_FAILED}, 사용 중지면 {@code PRODUCT_CATEGORY_INACTIVE}) →
     * Item Code 겹침(삭제된 제품 포함). 품목군 행을 공유 잠금해 등록하는 사이에 품목군이 지워지지 않게 한다. 재고는 0이다.
     */
    @Transactional
    public ProductView create(ProductFields fields, UUID actorId) {
        checkCategory(fields.categoryId());
        if (products.existsByItemCode(fields.itemCode())) {
            throw new BusinessException(ErrorCode.PRODUCT_ITEM_CODE_DUPLICATE);
        }
        Product product = Product.create(fields, actorId);
        save(product);
        return read(product.id());
    }

    /**
     * 보낸 항목만 바꾼다 (API 목록 "제품 수정"). 검사 순서: 없음 404 → version → 이력 있는 제품의 시리얼 관리 변경({@code
     * PRODUCT_SERIAL_LOCKED}) → 이력 있는 제품의 Item Code·단위 변경({@code RECORD_CORRECT} 없으면 403, 사유 없으면 400 {@code VALIDATION_FAILED})
     * → Item Code 겹침 → 새 품목군 → 지금·새 품목군을 범위로 잡은 진행 중 실사(400 {@code STOCK_COUNT_LOCKED}, INV-48). 지금과 같은 값은 바꾸지 않은 것으로 본다. Item Code·단위를 바꾸면 이력 여부와 상관없이 제품 변경 이력에 남긴다(#78). 단위는 지난 기록에도 지금 단위로 보이므로 이력 있는 제품은 Item Code처럼 정정 권한과 사유를 받는다(CP12).
     *
     * @param canCorrectRecords 요청한 사람에게 {@code RECORD_CORRECT}가 있는지
     */
    @Transactional
    public ProductView update(
            UUID id, int version, ProductFields fields, String reason, boolean canCorrectRecords, UUID actorId) {
        Product product = find(id);
        product.checkVersion(version);
        boolean itemCodeChanges =
                fields.itemCode() != null && !fields.itemCode().equals(product.itemCode());
        boolean serialChanges = fields.serialManaged() != null && fields.serialManaged() != product.serialManaged();
        boolean unitChanges = fields.unit() != null && !fields.unit().equals(product.unit());
        boolean categoryChanges =
                fields.categoryId() != null && !fields.categoryId().equals(product.categoryId());
        if ((itemCodeChanges || unitChanges || serialChanges) && usages.hasHistory(id)) {
            if (serialChanges) {
                throw new BusinessException(ErrorCode.PRODUCT_SERIAL_LOCKED);
            }
            if (!canCorrectRecords) {
                throw new BusinessException(ErrorCode.FORBIDDEN);
            }
            if (reason == null || reason.isBlank()) {
                throw BusinessException.invalidField("reason", "REQUIRED", "이력이 있는 제품의 Item Code·단위를 바꾸려면 사유가 필요합니다");
            }
        }
        if (itemCodeChanges && products.existsByItemCode(fields.itemCode())) {
            throw new BusinessException(ErrorCode.PRODUCT_ITEM_CODE_DUPLICATE);
        }
        if (categoryChanges) {
            checkCategory(fields.categoryId());
            List<String> counting = usages.countingCategories(List.of(product.categoryId(), fields.categoryId()));
            if (!counting.isEmpty()) {
                throw new BusinessException(ErrorCode.STOCK_COUNT_LOCKED, null, "INV-48", Map.of("countNos", counting));
            }
        }
        String oldItemCode = product.itemCode();
        String oldName = product.productName();
        String oldUnit = product.unit();
        boolean nameChanges =
                fields.productName() != null && !fields.productName().equals(oldName);
        product.change(fields, actorId);
        save(product);
        if (itemCodeChanges) {
            changes.save(ProductChange.of(id, "itemCode", oldItemCode, fields.itemCode(), reason, actorId));
        }
        if (unitChanges) {
            changes.save(ProductChange.of(id, "unit", oldUnit, fields.unit(), reason, actorId));
        }
        // 제품명·시리얼 관리도 변경 이력에 남긴다(MS10).
        if (nameChanges) {
            changes.save(ProductChange.of(id, "productName", oldName, fields.productName(), null, actorId));
        }
        if (serialChanges) {
            changes.save(ProductChange.of(
                    id,
                    "serialManaged",
                    String.valueOf(!fields.serialManaged()),
                    String.valueOf(fields.serialManaged()),
                    null,
                    actorId));
        }
        return read(id);
    }

    /** 이력이 없는 제품만 소프트 삭제한다. 검사 순서: 없음 404 → version → 이력({@code PRODUCT_HAS_HISTORY}). Item Code는 다시 쓸 수 없다. */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Product product = find(id);
        product.checkVersion(version);
        if (usages.hasHistory(id)) {
            throw new BusinessException(ErrorCode.PRODUCT_HAS_HISTORY);
        }
        product.delete(actorId);
        products.saveAndFlush(product);
    }

    /**
     * 사용 중지 (INV-70·71·72). 검사 순서: 없음 404 → version → 남은 재고·문서·배정·대차(하나라도 있으면 {@code PRODUCT_IN_USE}, {@code
     * details}에 남은 양). 이미 중지된 제품이면 그대로 둔다.
     */
    @Transactional
    public ProductView deactivate(UUID id, int version, UUID actorId) {
        Product product = find(id);
        product.checkVersion(version);
        if (!product.active()) {
            return read(id);
        }
        ProductOpenUsage open = usages.openUsage(id);
        if (!open.equals(ProductOpenUsage.NONE)) {
            throw new BusinessException(ErrorCode.PRODUCT_IN_USE, null, "INV-71", open);
        }
        product.deactivate(actorId);
        products.saveAndFlush(product);
        changes.save(ProductChange.of(id, "isActive", "true", "false", null, actorId));
        return read(id);
    }

    /** 다시 사용. 검사 순서: 없음 404 → version → 품목군이 사용 중지면 {@code PRODUCT_CATEGORY_INACTIVE}. 이미 사용 중이면 그대로 둔다. */
    @Transactional
    public ProductView activate(UUID id, int version, UUID actorId) {
        Product product = find(id);
        product.checkVersion(version);
        if (product.active()) {
            return read(id);
        }
        checkCategory(product.categoryId());
        product.activate(actorId);
        products.saveAndFlush(product);
        changes.save(ProductChange.of(id, "isActive", "false", "true", null, actorId));
        return read(id);
    }

    /** 바꾼 시각 최신순. 제품이 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public Page<ProductChangeView> changes(UUID productId, Pageable pageable) {
        if (queries.findById(productId).isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        Page<ProductChangeView.Row> rows = queries.findChanges(productId, pageable);
        Map<UUID, String> names = userNames.namesOf(rows.getContent().stream()
                .map(ProductChangeView.Row::changedById)
                .distinct()
                .toList());
        return rows.map(row -> new ProductChangeView(
                row.id(),
                row.fieldName(),
                row.oldValue(),
                row.newValue(),
                row.reason(),
                new ProductChangeView.ChangedBy(row.changedById(), names.get(row.changedById())),
                row.changedAt()));
    }

    /** 고치기 전에 부른다. 행을 잠가 재고 처리(제품 공유 잠금)와 겹치지 않게 한다. */
    private Product find(UUID id) {
        return products.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private ProductView read(UUID id) {
        ProductView view = queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withHasHistory(usages.hasHistory(id));
    }

    /** 품목군 행을 공유 잠금하고 사용 중인지 본다. */
    private void checkCategory(UUID categoryId) {
        Boolean active = categories
                .lockActiveForProduct(categoryId)
                .orElseThrow(() -> BusinessException.invalidField("categoryId", "NOT_FOUND", "없는 품목군입니다"));
        if (!active) {
            throw new BusinessException(ErrorCode.PRODUCT_CATEGORY_INACTIVE);
        }
    }

    /** 같은 Item Code로 동시에 등록·변경하면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. */
    private void save(Product product) {
        try {
            products.saveAndFlush(product);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(ITEM_CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.PRODUCT_ITEM_CODE_DUPLICATE);
            }
            throw e;
        }
    }
}
