package kr.co.unipoint.asset.user.domain;

import java.util.Optional;
import java.util.UUID;

/** 계정 저장소. 삭제된 계정은 {@link UserAccount}의 {@code @SQLRestriction}으로 보이지 않는다. 구현은 {@code infrastructure/persistence}. */
public interface UserAccountRepository {

    Optional<UserAccount> findById(UUID id);

    /** 삭제된 계정까지 본다. 로그인 ID는 삭제와 상관없이 하나뿐이다. */
    boolean existsByLoginId(String loginId);

    /** 계정 삭제용. 계정 행을 잠근 뒤 로그인한 적이 없는지 다시 본다. 잠금 때문에 확인과 삭제 사이에 로그인 기록이 생기지 않는다. */
    boolean lockNeverLoggedIn(UUID id);

    UserAccount saveAndFlush(UserAccount account);

    void flush();
}
