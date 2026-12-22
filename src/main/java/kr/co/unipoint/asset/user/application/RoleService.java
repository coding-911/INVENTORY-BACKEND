package kr.co.unipoint.asset.user.application;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.user.domain.Permission;
import kr.co.unipoint.asset.user.domain.Role;
import kr.co.unipoint.asset.user.domain.RoleAssignments;
import kr.co.unipoint.asset.user.domain.RoleChange;
import kr.co.unipoint.asset.user.domain.RoleChangeRepository;
import kr.co.unipoint.asset.user.domain.RoleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 역할 목록·상세·만들기·수정·삭제, 권한 목록 (API 목록 "역할 …", "권한 목록", 권한 매트릭스 1.2·1.5·1.6, INV-88). 조회는 로그인한 누구나, 바꾸기는
 * {@code USER_MANAGE}(컨트롤러가 본다).
 *
 * <p>역할의 권한을 바꿔도 세션은 끊지 않는다. 권한은 요청마다 DB에서 읽으므로 그 역할인 사람들의 다음 요청부터 적용된다(R5).
 */
@Service
public class RoleService {

    private static final String CODE_UNIQUE = "ux_roles_code";
    private static final String NAME_UNIQUE = "ux_roles_name";

    private final RoleQueries queries;
    private final RoleRepository roles;
    private final RoleAssignments assignments;
    private final RoleChangeRepository changes;

    RoleService(RoleQueries queries, RoleRepository roles, RoleAssignments assignments, RoleChangeRepository changes) {
        this.queries = queries;
        this.roles = roles;
        this.assignments = assignments;
        this.changes = changes;
    }

    /** 삭제된 역할은 빼고 코드 순으로 준다. 역할은 몇 개뿐이라 페이지가 없다. */
    @Transactional(readOnly = true)
    public List<RoleView> list() {
        return queries.findAll();
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        return queries.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /** 시스템이 정한 권한 13개, 보여 주는 순서(sort_order)대로. */
    @Transactional(readOnly = true)
    public List<PermissionView> permissions() {
        return queries.findAllPermissions();
    }

    /**
     * 코드·이름은 삭제된 역할과도 겹치면 안 된다(ADR-13). 동시에 같은 코드·이름으로 만들면 늦은 쪽이 유니크 인덱스에 막히고 같은 오류가 된다.
     *
     * @param permissions 없으면 권한 없는 역할
     */
    @Transactional
    public RoleView create(
            String code, String name, String description, Collection<Permission> permissions, UUID actorId) {
        Role role = Role.create(code, name, description, permissions == null ? List.of() : permissions, actorId);
        if (roles.existsByCode(code)) {
            throw new BusinessException(ErrorCode.ROLE_CODE_DUPLICATE);
        }
        if (roles.existsByName(name)) {
            throw new BusinessException(ErrorCode.ROLE_NAME_DUPLICATE);
        }
        return saveAndRead(role);
    }

    /** 검사 순서: 없음 404 → 관리자 역할 → version → 권한 규칙(R3) → 이름 겹침. */
    @Transactional
    public RoleView update(
            UUID id, int version, String name, String description, Collection<Permission> permissions, UUID actorId) {
        Role role = roles.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        role.checkWritable(version);
        if (name != null && roles.existsByNameAndIdNot(name, id)) {
            throw new BusinessException(ErrorCode.ROLE_NAME_DUPLICATE);
        }
        String oldPermissions = role.permissionList();
        role.change(version, name, description, permissions, actorId);
        RoleView view = saveAndRead(role);
        // 권한 변경은 변경 이력에 남긴다(MS10). 이름·설명은 남기지 않는다.
        if (!oldPermissions.equals(role.permissionList())) {
            changes.save(RoleChange.of(id, "permissions", oldPermissions, role.permissionList(), actorId));
        }
        return view;
    }

    /**
     * 역할 행을 잠근 뒤 그 역할인 계정(삭제된 계정 제외)이 없을 때만 지운다(R4). 잠금 때문에 확인과 삭제 사이에 이 역할로 계정이 생기지 않는다.
     */
    @Transactional
    public void delete(UUID id, int version, UUID actorId) {
        Role role = roles.findForDelete(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        role.checkWritable(version);
        if (assignments.isInUse(id)) {
            throw new BusinessException(ErrorCode.ROLE_IN_USE, null, "INV-88", null);
        }
        role.delete(version, actorId);
        roles.flush();
    }

    /** 저장한 내용을 조회 응답과 같은 쿼리로 다시 읽는다(권한 순서·시각 형식이 조회와 같게). */
    private RoleView saveAndRead(Role role) {
        try {
            roles.saveAndFlush(role);
        } catch (DataIntegrityViolationException e) {
            throw duplicate(e);
        }
        return queries.findById(role.id()).orElseThrow();
    }

    private static RuntimeException duplicate(DataIntegrityViolationException e) {
        String message = String.valueOf(e.getMostSpecificCause().getMessage());
        if (message.contains(CODE_UNIQUE)) {
            return new BusinessException(ErrorCode.ROLE_CODE_DUPLICATE);
        }
        if (message.contains(NAME_UNIQUE)) {
            return new BusinessException(ErrorCode.ROLE_NAME_DUPLICATE);
        }
        return e;
    }
}
