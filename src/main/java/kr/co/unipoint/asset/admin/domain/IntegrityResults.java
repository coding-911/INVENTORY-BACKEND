package kr.co.unipoint.asset.admin.domain;

/**
 * 정합성 점검 결과 기록 ({@code admin.integrity_check_results}). 어긋남을 찾으면 행을 만들고 이미 열린 행이 있으면 마지막 발견 시각만 바꾸며, 이번 점검에서 다시
 * 나오지 않은 열린 행은 해결로 닫는다. 구현은 {@code infrastructure/persistence}.
 */
public interface IntegrityResults {

    /** 점검을 하나씩 돌린다. 끝날 때(트랜잭션 끝)까지 다른 점검은 기다린다. */
    void lockRun();

    /**
     * 한 항목을 돌려 찾은 것을 남긴다.
     *
     * @return 새로 연 결과 수
     */
    long record(IntegrityCheck check);

    /**
     * 이번 트랜잭션에서 다시 나오지 않은 열린 결과를 해결로 닫는다. 모든 항목을 {@link #record}한 뒤 부른다.
     *
     * @return 닫은 수
     */
    long resolveMissing();

    long openCount();
}
