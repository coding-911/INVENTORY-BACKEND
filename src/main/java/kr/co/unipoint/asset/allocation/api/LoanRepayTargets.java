package kr.co.unipoint.asset.allocation.api;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * 차입 상환 배정({@code LOAN_REPAY}, #89)이 대차 문서에 묻는 것. 대차 문서는 loan이 가지므로 allocation이 이 인터페이스를 부르고 loan이 구현한다
 * (docs/dev/directory-structure.md 5절 규칙 7). 호출하는 쪽 트랜잭션 안에서 부른다.
 */
public interface LoanRepayTargets {

    /**
     * 차입 상환 대상이 될 수 있는지 보고 대차 문서를 잠근다(배정 중 문서가 정산·취소되지 않게). 같은 장비로 갚는(①) 진행 중인 차입만 된다. 오류: 없는 문서 400
     * ({@code field} NOT_FOUND), 차입·진행 중·① 방식이 아님 {@code LOAN_STATE_INVALID}.
     *
     * @param field 오류에 쓸 요청 필드 이름
     */
    void lockForRepay(UUID loanDocumentId, String field);

    /** 화면 표시용 대차 번호. 삭제된 문서도 준다. */
    Map<UUID, String> loanNos(Collection<UUID> loanDocumentIds);
}
