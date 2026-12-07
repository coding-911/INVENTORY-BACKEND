package kr.co.unipoint.asset.admin.api;

/**
 * 정합성 점검 (INV-78, 가이드 O5). 월 마감이 마감 직전에 점검을 돌리고 해결 안 된 결과가 있으면 마감을 막는다. 구현은 admin.
 */
public interface IntegrityChecks {

    /**
     * 점검 C1~을 모두 돌려 결과를 남긴다. 부르는 쪽 트랜잭션과 따로 저장한다(부르는 쪽이 막혀도 점검 결과·알림은 남는다). 이미 돌고 있으면 끝날 때까지 기다린 뒤
     * 돌린다. 새로 걸린 것이 있으면 {@code AUDIT_VIEW} 권한자마다 알림을 남긴다.
     */
    RunResult run();

    /** 해결되지 않은 결과 수. */
    long openCount();

    /**
     * @param openCount 점검 뒤 해결되지 않은 결과 수
     * @param newCount 이번에 새로 걸린 수
     * @param resolvedCount 이번에 더 이상 걸리지 않아 해결된 수
     */
    record RunResult(long openCount, long newCount, long resolvedCount) {}
}
