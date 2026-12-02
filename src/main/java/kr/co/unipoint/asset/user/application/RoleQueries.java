package kr.co.unipoint.asset.user.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 역할·권한 화면 조회. 삭제된 역할은 없는 것으로 본다. 구현은 {@code infrastructure/persistence}. */
public interface RoleQueries {

    /** 코드 순. */
    List<RoleView> findAll();

    Optional<RoleView> findById(UUID id);

    /** 시스템이 정한 권한, 보여 주는 순서(sort_order)대로. */
    List<PermissionView> findAllPermissions();
}
