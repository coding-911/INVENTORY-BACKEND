package kr.co.unipoint.asset.product.application;

import java.util.List;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.domain.Category;
import kr.co.unipoint.asset.product.domain.CategoryRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 품목군 목록·추가 (API 목록 "품목군 목록", "품목군 추가"). 목록은 로그인한 누구나, 추가는 {@code MASTER_MANAGE}(컨트롤러가 본다). */
@Service
public class CategoryService {

    private static final String CODE_UNIQUE = "ux_product_categories_code";

    private final CategoryRepository categories;
    private final CategoryQueries queries;

    CategoryService(CategoryRepository categories, CategoryQueries queries) {
        this.categories = categories;
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list(Boolean active) {
        return queries.findAll(active);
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
        try {
            categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains(CODE_UNIQUE)) {
                throw new BusinessException(ErrorCode.CATEGORY_CODE_DUPLICATE);
            }
            throw e;
        }
        return queries.findById(category.id()).orElseThrow();
    }
}
