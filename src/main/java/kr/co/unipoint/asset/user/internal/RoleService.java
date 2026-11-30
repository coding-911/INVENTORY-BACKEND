package kr.co.unipoint.asset.user.internal;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 역할 목록·하나, 권한 목록 (API 목록 "역할 목록", "역할 하나", "권한 목록", 권한 매트릭스 1.2·1.5). 로그인한 누구나 본다. 역할 만들기·수정·삭제는
 * 따로 만든다.
 */
@Service
public class RoleService {

    private final RoleStore roles;

    RoleService(RoleStore roles) {
        this.roles = roles;
    }

    /** 삭제된 역할은 빼고 코드 순으로 준다(2026-11-30 확정). 역할은 몇 개뿐이라 페이지가 없다. */
    @Transactional(readOnly = true)
    public List<RoleView> list() {
        return roles.findAll();
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        return roles.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /** 시스템이 정한 권한 13개, 보여 주는 순서(sort_order)대로. */
    @Transactional(readOnly = true)
    public List<PermissionView> permissions() {
        return roles.findAllPermissions();
    }

    /**
     * @param permissions 역할에 넣은 권한 코드, 권한 목록 순서
     * @param updatedAt 고친 적이 없으면 null
     */
    public record RoleView(
            UUID id,
            String code,
            String name,
            String description,
            List<String> permissions,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            int version) {}

    public record PermissionView(String code, String name, String description) {}
}
