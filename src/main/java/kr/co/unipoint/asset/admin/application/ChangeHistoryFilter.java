package kr.co.unipoint.asset.admin.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 통합 변경 이력 조건. 비운 조건은 보지 않는다.
 *
 * @param targetTypes 비우면 모든 대상
 * @param projectId 그 프로젝트의 거래 문서·대차 문서·배정의 변경만
 * @param keyword 대상 이름(문서 번호·대차 번호·Item Code·시리얼·달 등)에 들어간 글자
 * @param changedFrom 바꾼 날(기록 시각, 서울 기준)부터
 * @param changedTo 바꾼 날까지(그날 포함)
 */
public record ChangeHistoryFilter(
        List<ChangeTargetType> targetTypes,
        UUID targetId,
        UUID projectId,
        String keyword,
        UUID changedBy,
        LocalDate changedFrom,
        LocalDate changedTo) {}
