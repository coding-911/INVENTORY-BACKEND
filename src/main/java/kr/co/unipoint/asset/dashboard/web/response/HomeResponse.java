package kr.co.unipoint.asset.dashboard.web.response;

import java.util.List;
import java.util.UUID;

/**
 * 홈 화면 집계 응답 (#76·#96).
 *
 * @param projectCounts 진행 중 프로젝트 수(스탁 제외). 그 구분의 문서(취소·삭제 제외)가 있는 프로젝트를 세고, 두 구분이 다 있으면 두 곳에 모두 센다
 * @param categories 품목군 순서(sortOrder, code)대로. 사용 중인 품목군 전부와, 사용 중지했어도 창고 재고가 남은 품목군
 */
public record HomeResponse(ProjectCounts projectCounts, List<CategoryStock> categories) {

    public record ProjectCounts(long purchase, long sales, long preOrder) {}

    /**
     * @param warehouseQuantity 자사 창고에 있는 재고(상태·소유 전체: 검수 대기·불량·수리 중·빌려 온 것 포함)
     * @param availableQuantity 그중 배정 가능(정상 재고 − 활성 보유 배정, 제품·소유마다 0 아래로 내려가지 않음)
     */
    public record CategoryStock(Category category, long warehouseQuantity, long availableQuantity) {}

    public record Category(UUID id, String code, String name, int sortOrder) {}
}
