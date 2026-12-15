package kr.co.unipoint.asset.common.api;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;

/**
 * 같은 요청이 두 번 와도 한 번만 반영한다 (INV-08, docs/api/api-spec.md 1.5, docs/db/table-definition.md 5.12).
 *
 * <p>컨트롤러가 {@code Idempotency-Key} 헤더와 함께 부른다. 업무 동작은 헤더를 필수({@code @RequestHeader("Idempotency-Key") UUID})로,
 * 일반 등록·수정은 선택({@code required = false})으로 받는다.
 *
 * <pre>{@code
 * return idempotency.execute(key, userId, "delivery.receipt", request,
 *         () -> ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(service.receive(request))));
 * }</pre>
 *
 * <ul>
 *   <li>처음 온 키: 키를 따로 저장(IN_PROGRESS)한 뒤 업무 트랜잭션에서 키를 잠그고 처리하고, 같은 트랜잭션에서 응답을 저장한다(DONE).
 *   <li>업무 오류(4xx)로 끝나면 그 응답을 저장하고, 서버 오류(5xx)면 키를 지운다. 공통 예외 처리기가 한다.
 *   <li>같은 키가 다시 오면: 요청자가 다르면 400 {@code REQUEST_KEY_REUSED}. 처리 중이면 내용이 달라도 409
 *       {@code REQUEST_IN_PROGRESS}. 끝났으면 동작·요청 내용이 다를 때 400 {@code REQUEST_KEY_REUSED}, 같으면 처음 응답을 그대로 돌려준다.
 *   <li>처리 중에 서버가 멈춰 2분 넘게 IN_PROGRESS로 남고 잠금도 없는 키는 버려진 것으로 본다. 같은 요청이면 넘겨받아 다시 처리하고, 다르면 400
 *       {@code REQUEST_KEY_REUSED}.
 * </ul>
 */
public interface IdempotencyExecutor {

    /**
     * @param key {@code Idempotency-Key} 헤더. null이면(선택인 API에서 보내지 않음) 기록 없이 처리한다
     * @param userId 요청자
     * @param action API 동작 이름. 예: {@code delivery.receipt}
     * @param request 요청 내용(본문, 필요하면 경로의 id도 담은 객체). 해시를 비교해 다른 요청에 같은 키를 쓰면 막는다
     * @param work 업무 처리와 응답 만들기
     */
    ResponseEntity<?> execute(
            UUID key, UUID userId, String action, Object request, Supplier<? extends ResponseEntity<?>> work);
}
