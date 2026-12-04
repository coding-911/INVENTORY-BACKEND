package kr.co.unipoint.asset.admin.domain;

import java.util.Optional;
import java.util.UUID;

/** 승인·확인 요청 저장소. 구현은 {@code infrastructure/persistence}. */
public interface ReviewRequestRepository {

    /** 행을 잠그고(PESSIMISTIC_WRITE) 읽는다. 같은 요청을 동시에 처리하면 뒤 요청은 앞 요청이 끝난 뒤 상태를 본다. */
    Optional<ReviewRequest> lockById(UUID id);

    ReviewRequest saveAndFlush(ReviewRequest request);
}
