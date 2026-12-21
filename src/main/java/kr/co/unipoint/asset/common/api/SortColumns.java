package kr.co.unipoint.asset.common.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;

/**
 * 목록의 {@code sort} 파라미터를 SQL {@code ORDER BY}로 바꾼다 (docs/api/api-spec.md 1.7). API마다 정렬할 수 있는 항목과 그 컬럼을 정해 두고, 그
 * 밖의 항목이면 400 {@code VALIDATION_FAILED}다. 컬럼 이름은 이 표에서만 가져오므로 요청 값이 SQL에 들어가지 않는다.
 *
 * <p>값이 같은 행끼리 페이지마다 순서가 바뀌지 않도록 마지막에 기본 키를 붙인다. 빈 값(null)은 오름차순·내림차순 모두 뒤에 둔다.
 *
 * @param columns 응답 필드 이름 → SQL 컬럼
 * @param tieBreaker 마지막에 붙일 기본 키 컬럼. 예: {@code u.id}
 */
public record SortColumns(Map<String, String> columns, String tieBreaker) {

    public SortColumns {
        columns = Map.copyOf(columns);
    }

    /** {@code ORDER BY …}. 정렬을 주지 않았으면 기본 키 순이다(컨트롤러가 기본 정렬을 준다). */
    public String orderBy(Sort sort) {
        return orderBy(sort, null);
    }

    /**
     * 검색어와 똑같은 행을 먼저 두는 {@code ORDER BY …} (api-spec 1.7). 부분 일치가 많아도 첫 쪽에 똑같은 것이 빠지지 않는다.
     *
     * @param exact 똑같으면 참인 SQL 조건(파라미터만 쓴다). null이면 {@link #orderBy(Sort)}와 같다
     */
    public String orderBy(Sort sort, String exact) {
        List<String> terms = new ArrayList<>();
        if (exact != null) {
            terms.add("CASE WHEN " + exact + " THEN 0 ELSE 1 END");
        }
        for (Sort.Order order : sort) {
            String column = columns.get(order.getProperty());
            if (column == null) {
                throw BusinessException.invalidField("sort", "NOT_SORTABLE", "정렬할 수 없는 항목입니다: " + order.getProperty());
            }
            terms.add(column + (order.isAscending() ? " ASC" : " DESC") + " NULLS LAST");
        }
        terms.add(tieBreaker);
        return "ORDER BY " + String.join(", ", terms);
    }
}
