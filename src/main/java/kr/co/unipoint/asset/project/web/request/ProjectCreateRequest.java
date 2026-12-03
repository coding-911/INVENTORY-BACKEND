package kr.co.unipoint.asset.project.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 프로젝트 만들기 요청 (API 목록 "프로젝트 만들기"). 코드는 서버가 붙인다(#97). 선택 항목의 빈 문자열은 값 없음 (API 명세서 1.9).
 *
 * @param customerId 고객사. 사용 중인 거래처여야 한다
 */
public record ProjectCreateRequest(
        @NotBlank @Size(max = 200) String projectName, UUID customerId, String note) {}
