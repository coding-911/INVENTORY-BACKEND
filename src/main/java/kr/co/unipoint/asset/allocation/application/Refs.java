package kr.co.unipoint.asset.allocation.application;

import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.allocation.domain.AllocationSource;
import kr.co.unipoint.asset.allocation.domain.AllocationTarget;

/**
 * 응답 객체가 다른 기록을 가리키는 모양 (API 명세서 3절). 응답에서도 그대로 쓴다. OpenAPI 스키마 이름이 클래스 이름이라 다른 모듈의 같은 이름 참조와 필드를
 * 똑같이 둔다.
 */
public final class Refs {

    private Refs() {}

    public record ProjectRef(UUID id, String projectCode, String projectName) {}

    public record PartnerRef(UUID id, String partnerName) {}

    /**
     * Item Code·제품명은 지금 값이다.
     *
     * @param unit 제품 단위(예: EA)
     */
    public record ProductRef(UUID id, String itemCode, String productName, String unit) {}

    public record UserRef(UUID id, String name) {}

    /** @param serialNo 미확인 장비면 null */
    public record EquipmentRef(UUID id, String serialNo) {}

    public record LocationRef(UUID id, String locationCode, String locationName, String locationType) {}

    /**
     * 배정 대상. 프로젝트 배정이면 {@code project}, 차입 상환({@code LOAN_REPAY})이면 {@code loanDocument}.
     */
    public record AllocationTargetRef(AllocationTarget type, ProjectRef project, LoanDocumentRef loanDocument) {

        /** 대차 번호를 채운다(배정 조회는 대차 테이블을 읽지 않는다). */
        public AllocationTargetRef withLoanNo(Map<UUID, String> loanNos) {
            return loanDocument == null
                    ? this
                    : new AllocationTargetRef(
                            type, project, new LoanDocumentRef(loanDocument.id(), loanNos.get(loanDocument.id())));
        }
    }

    /** 차입 상환 대상 차입 문서. */
    public record LoanDocumentRef(UUID id, String loanNo) {}

    /**
     * 거래 문서 품목. 예정 배정의 출처, 입고로 전환된 배정의 출처 발주 품목.
     *
     * @param tradeType {@code PURCHASE}·{@code PRE_ORDER}
     * @param documentNo 문서번호가 없으면 null
     * @param partner 공급사
     */
    public record TradeLineRef(
            UUID id, int lineNo, UUID documentId, String documentNo, String tradeType, PartnerRef partner) {}

    /**
     * 다른 배정. 옮김·전환 이력의 상대 배정에 쓴다.
     *
     * @param sourceType 전환 이력에서 상대가 전환 전(앞 단계)인지 전환 뒤인지 화면이 가린다
     */
    public record AllocationRef(UUID id, AllocationTargetRef target, AllocationSource sourceType) {}

    /**
     * 배정 이력을 만든 재고 처리 묶음(입고·검수 전환, 출고 소진, 자동 해제). 처리 취소로 되돌린 줄(음수)은 취소된 원래 처리 묶음을 가리킨다.
     *
     * @param transactionType 처리 유형(예: {@code ISSUE}, {@code RECEIPT})
     */
    public record AllocationTransactionRef(UUID id, String transactionNo, String transactionType) {}
}
