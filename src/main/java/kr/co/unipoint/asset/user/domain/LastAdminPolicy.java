package kr.co.unipoint.asset.user.domain;

import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.springframework.stereotype.Component;

/** 도메인 서비스: 사용 중인 관리자가 한 명도 남지 않게 막는다 (INV-80). */
@Component
public class LastAdminPolicy {

    private final AdminRoster roster;

    LastAdminPolicy(AdminRoster roster) {
        this.roster = roster;
    }

    /**
     * 사용 중인 관리자 역할 계정을 줄이려 하면(역할 바꾸기·사용 중지), 관리자 역할 행을 잠근 뒤 다른 사용 중인 관리자가 있는지 본다. 없으면 400 {@code
     * USER_LAST_ADMIN}. 잠금 때문에 동시에 줄이는 요청은 앞의 것이 끝난 뒤 그 결과를 보고 판단한다. 관리자 역할이 아닌 계정이면 아무것도 하지 않는다.
     */
    public void checkNotLastAdmin(UserAccount account) {
        UUID adminRoleId = roster.adminRoleId();
        if (!adminRoleId.equals(account.roleId())) {
            return;
        }
        roster.lockAdminRole(adminRoleId);
        if (!roster.hasOtherActiveUserWithRole(adminRoleId, account.id())) {
            throw new BusinessException(ErrorCode.USER_LAST_ADMIN, null, "INV-80", null);
        }
    }
}
