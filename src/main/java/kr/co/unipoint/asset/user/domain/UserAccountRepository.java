package kr.co.unipoint.asset.user.domain;

import java.util.Optional;
import java.util.UUID;

/** 계정 저장소. 삭제된 계정은 {@link UserAccount}의 {@code @SQLRestriction}으로 보이지 않는다. 구현은 {@code infrastructure/persistence}. */
public interface UserAccountRepository {

    Optional<UserAccount> findById(UUID id);

    boolean existsByLoginId(String loginId);

    UserAccount saveAndFlush(UserAccount account);
}
