package kr.co.unipoint.asset.user.domain;

import java.util.UUID;

/** 계정에 역할을 넣고 빼는 사이의 확인과 잠금 (권한 매트릭스 1.6 R4). 구현은 {@code infrastructure/persistence}. */
public interface RoleAssignments {

    /** 그 역할인 계정(삭제된 계정 제외)이 있는지 (R4). */
    boolean isInUse(UUID roleId);

    /**
     * 계정에 이 역할을 넣기 전에 역할 행을 잠근다(R4). 역할 삭제는 같은 행을 {@code FOR UPDATE}로 잠그므로, 삭제 중이면 끝날 때까지 기다린 뒤 다시 보고
     * 삭제됐으면 false다. {@code FOR KEY SHARE}라서 역할 이름·권한 수정과는 서로 기다리지 않는다.
     */
    boolean lockForAccount(UUID roleId);
}
