package kr.co.unipoint.asset.product.application;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 품목군 목록 (API 목록 "품목군 목록"). 로그인한 누구나. */
@Service
public class CategoryService {

    private final CategoryQueries queries;

    CategoryService(CategoryQueries queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list(Boolean active) {
        return queries.findAll(active);
    }
}
