package kr.co.unipoint.asset.admin.application;

import kr.co.unipoint.asset.admin.domain.IntegrityCheck;

/**
 * 정합성 점검 결과 목록 조건.
 *
 * @param openOnly true면 해결되지 않은 것만
 * @param checkCode 없으면 모든 항목
 * @param targetType 없으면 모든 대상 유형
 */
public record IntegrityResultFilter(boolean openOnly, IntegrityCheck checkCode, String targetType) {}
