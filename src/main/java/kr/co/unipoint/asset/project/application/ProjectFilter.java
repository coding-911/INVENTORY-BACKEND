package kr.co.unipoint.asset.project.application;

import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.project.domain.ProjectStatus;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 프로젝트 목록 검색 조건 (API 목록 "프로젝트 목록"). 모두 주지 않으면 조건 없음.
 *
 * @param keyword 프로젝트명·코드에 들어 있는 글자(대소문자 무시). 비었으면 null
 * @param customerId 고객사
 * @param partnerId 고객사가 이 거래처이거나 이 거래처의 문서(삭제되지 않은 것)가 있는 프로젝트(거래처 상세, S-27)
 * @param tradeType 이 구분의 문서(삭제되지 않은 것)가 있는 프로젝트
 * @param statuses 상태 중 하나. 비었으면 보지 않는다
 * @param includeStock 스탁 프로젝트를 넣을지. null이면 넣는다
 */
public record ProjectFilter(
        String keyword,
        UUID customerId,
        UUID partnerId,
        TradeType tradeType,
        List<ProjectStatus> statuses,
        Boolean includeStock) {

    public ProjectFilter {
        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        includeStock = includeStock == null || includeStock;
    }
}
