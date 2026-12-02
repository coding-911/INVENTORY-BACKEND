package kr.co.unipoint.asset.user.domain;

import java.util.UUID;

/** 관리자 역할 계정 명단 확인과 잠금 (INV-80). {@link LastAdminPolicy}가 쓴다. 구현은 {@code infrastructure/persistence}. */
public interface AdminRoster {

    /** 관리자 역할의 id. 관리자 역할은 고치거나 지울 수 없으므로(R1) 늘 있다. */
    UUID adminRoleId();

    /**
     * 관리자 역할 계정을 줄이기(역할 바꾸기·사용 중지·삭제) 전에 관리자 역할 행을 잠근다. 줄이는 요청끼리 차례로 처리되어, 둘이 동시에 "다른 관리자가 있다"고 보고
     * 마지막 두 명을 함께 줄이지 못한다. 관리자 역할로 계정을 만들거나 바꾸는 쪽({@link RoleAssignments#lockForAccount})도 이 잠금이 풀릴 때까지
     * 기다린다.
     */
    void lockAdminRole(UUID adminRoleId);

    /** 이 계정 말고 그 역할의 사용 중인 계정(삭제된 계정 제외)이 있는지. 관리자 역할 행을 잠근 뒤 부른다. */
    boolean hasOtherActiveUserWithRole(UUID roleId, UUID exceptId);
}
