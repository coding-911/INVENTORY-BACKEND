package kr.co.unipoint.asset.user.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 계정 관리 화면 조회. 삭제된 계정은 없는 것으로 본다. 구현은 {@code infrastructure/persistence}. */
public interface UserQueries {

    /** 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    Page<UserView> findPage(UserFilter filter, Pageable pageable);

    Optional<UserView> findById(UUID id);
}
