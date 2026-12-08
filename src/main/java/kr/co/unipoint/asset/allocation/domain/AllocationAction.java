package kr.co.unipoint.asset.allocation.domain;

/**
 * 배정 이력 동작 (테이블 정의서 5.7). 이력 수량: 배정 = 배정한 수량, 변경 = 늘거나 준 수량(줄면 음수), 해제 = 풀린 수량, 소진 = 출고로 쓴 수량(출고 취소로 되돌리면 음수), 전환 = 출처가
 * 바뀐 수량(입고·검수 취소로 되돌리면 음수, 두 줄이 서로 상대 배정을 가리킨다), 옮김(내보냄·받음) = 옮긴 수량. 옮김 두 줄은 서로 상대 배정을 가리킨다.
 */
public enum AllocationAction {
    ALLOCATE,
    CHANGE,
    RELEASE,
    CONSUME,
    CONVERT,
    MOVE_OUT,
    MOVE_IN
}
