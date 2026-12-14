package kr.co.unipoint.asset.product.application;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.domain.Category;
import kr.co.unipoint.asset.product.domain.CategoryRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 품목군 목록·추가·수정·삭제 (API 목록 "품목군 …"). 목록은 로그인한 누구나, 나머지는 {@code MASTER_MANAGE}(컨트롤러가 본다). */
@Service
public class CategoryService {

    private static final String CODE_UNIQUE = "ux_product_categories_code";

    private final CategoryRepository categories;
    private final CategoryQueries queries;

    CategoryService(CategoryRepository categories, CategoryQueries queries) {
        this.categories = categories;
        this.queries = queries;
    }

    /** @param keyword 앞뒤 공백을 빼고, 비어 있으면 조건이 없다 */
    @Transactional(readOnly = true)
    public Page<CategoryView> list(String keyword, Boolean active, Pageable pageable) {
        String trimmed = keyword == null || keyword.isBlank() ? null : keyword.strip();
        return queries.findPage(trimmed, active, pageable);
    }

    /** 삭제된 품목군은 404. */
    @Transactional(readOnly = true)
    public CategoryView get(UUID id) {
        return queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 사용 중으로 추가한다. 코드가 삭제된 것을 포함해 이미 있으면 400 {@code CATEGORY_CODE_DUPLICATE}. 동시에 같은 코드를 넣으면 늦은 쪽이
     * 유니크 인덱스에 막히고 같은 오류가 된다.
     *
     * @param sortOrder null이면 맨 뒤
     */
    @Transactional
    public CategoryView add(String code, String name, Integer sortOrder) {
        if (categories.existsByCode(code)) {
            throw new BusinessException(ErrorCode.CATEGORY_CODE_DUPLICATE);
        }
        Category category = Category.create(code, name, sortOrder != null ? sortOrder : queries.nextSortOrder());
        save(category);
        return queries.findById(category.id()).orElseThrow();
    }

    /**
     * 보낸 항목만 바꾼다. 없거나 삭제된 품목군이면 404. 코드를 다른 것(삭제된 것 포함)과 겹치게 바꾸면 400 {@code
     * CATEGORY_CODE_DUPLICATE}. 사용 중지해도 이미 그 품목군인 제품은 그대로다(O3).
     */
    @Transactional
    public CategoryView update(UUID id, String code, String name, Integer sortOrder, Boolean active) {
        Category category = categories.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (code != null && !code.equals(category.code()) && categories.existsByCode(code)) {
            throw new BusinessException(ErrorCode.CATEGORY_CODE_DUPLICATE);
        }
        category.change(code, name, sortOrder, active);
        save(category);
        return queries.findById(id).orElseThrow();
    }

    /**
     * 소프트 삭제. 이 품목군을 가리키는 제품이 하나라도 있으면(삭제된 제품 포함) 400 {@code CATEGORY_IN_USE}. 행을 잠근 뒤 보므로 함께 들어오는
     * 수정·삭제와 겹치지 않는다. 없거나 이미 삭제됐으면 404.
     */
    @Transactional
    public void delete(UUID id, UUID actorId) {
        Category category = categories.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (categories.isUsedByProduct(id)) {
            throw new BusinessException(ErrorCode.CATEGORY_IN_USE);
        }
        category.delete(actorId);
        categories.saveAndFlush(category);
    }

    /** 동시에 같은 코드로 바꾸거나 넣으면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다. */
    private void save(Category category) {
        try {
            categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.CATEGORY_CODE_DUPLICATE);
            }
            throw e;
        }
    }
}
