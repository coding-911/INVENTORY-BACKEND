package kr.co.unipoint.asset.user.api;

import java.util.UUID;

/** 승인자 확인. 승인·확인 요청의 승인자는 {@code APPROVE} 권한이 있는 사용 중인 계정이어야 한다. 구현은 user. */
public interface Approvers {

    /** 지워지지 않은 사용 중인 계정이고 역할에 {@code APPROVE}가 있으면 true. */
    boolean isApprover(UUID userId);
}
