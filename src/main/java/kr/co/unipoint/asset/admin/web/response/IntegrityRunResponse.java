package kr.co.unipoint.asset.admin.web.response;

/**
 * 정합성 점검 지금 실행 결과.
 *
 * @param openCount 점검 뒤 해결되지 않은 결과 수
 * @param newCount 이번에 새로 걸린 수
 * @param resolvedCount 이번에 해결된 수
 */
public record IntegrityRunResponse(long openCount, long newCount, long resolvedCount) {}
