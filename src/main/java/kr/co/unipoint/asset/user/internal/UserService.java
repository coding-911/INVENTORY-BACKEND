package kr.co.unipoint.asset.user.internal;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.user.internal.LoginService.RoleRef;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 사용자 목록·하나 (API 목록 "사용자 목록", "사용자 하나"). {@code USER_MANAGE}는 컨트롤러가 본다. */
@Service
public class UserService {

    private final UserStore users;

    UserService(UserStore users) {
        this.users = users;
    }

    /** 삭제된 계정은 빼고 준다. 정렬할 수 없는 항목이면 400 {@code VALIDATION_FAILED}. */
    @Transactional(readOnly = true)
    public Page<UserView> list(UserFilter filter, Pageable pageable) {
        return users.findPage(filter, pageable);
    }

    /** 없거나 삭제됐으면 404. */
    @Transactional(readOnly = true)
    public UserView get(UUID id) {
        return users.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 사용자 목록 검색 조건. 모두 주지 않으면 조건 없음.
     *
     * @param keyword 로그인 ID·이름에 들어 있는 글자(대소문자 무시). 비었으면 null
     * @param roleCodes 역할 코드 중 하나. 비었으면 모든 역할
     * @param active 사용 여부. null이면 둘 다
     */
    public record UserFilter(String keyword, List<String> roleCodes, Boolean active) {

        public UserFilter {
            keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();
            roleCodes = roleCodes == null ? List.of() : List.copyOf(roleCodes);
        }
    }

    /**
     * 응답 객체 {@code User} 한 건 (API 명세서 3절).
     *
     * @param mustChangePassword 만들었거나 비밀번호를 초기화한 뒤 본인이 아직 바꾸지 않았으면 true (API 명세서 1.14)
     * @param lastLoginAt 로그인한 적이 없으면 null
     * @param updatedAt 고친 적이 없으면 null
     */
    public record UserView(
            UUID id,
            String loginId,
            String name,
            String email,
            boolean active,
            boolean mustChangePassword,
            RoleRef role,
            OffsetDateTime lastLoginAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            int version) {}
}
