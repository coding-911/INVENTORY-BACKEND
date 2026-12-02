package kr.co.unipoint.asset.user.domain;

import java.util.Optional;
import java.util.UUID;

/** 역할 저장소. 삭제된 역할은 {@link Role}의 {@code @SQLRestriction}으로 보이지 않는다. 구현은 {@code infrastructure/persistence}. */
public interface RoleRepository {

    Optional<Role> findById(UUID id);

    /**
     * 역할 삭제용. 행을 잠가, 지우는 사이에 이 역할로 계정이 만들어지거나 계정의 역할이 이 역할로 바뀌지 않게 한다(R4). 계정 쪽도 같은 역할 행을 잠근 뒤
     * 쓴다({@link RoleAssignments#lockForAccount}).
     */
    Optional<Role> findForDelete(UUID id);

    /** 삭제된 역할까지 본다. 코드·이름은 삭제와 상관없이 하나뿐이다. */
    boolean existsByCode(String code);

    /** 삭제된 역할까지 본다. */
    boolean existsByName(String name);

    /** 삭제된 역할까지 본다. */
    boolean existsByNameAndIdNot(String name, UUID id);

    Role saveAndFlush(Role role);

    void flush();
}
