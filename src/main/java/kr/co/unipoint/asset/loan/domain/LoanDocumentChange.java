package kr.co.unipoint.asset.loan.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 대차 문서 변경 이력 한 건 ({@code loan.loan_document_changes}, 테이블 정의서 5.9). 수정·기한·승인·삭제·복구를 남긴다(INV-53). 고치지 않는다. */
@Entity
@Table(schema = "loan", name = "loan_document_changes")
public class LoanDocumentChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID loanId;

    private UUID lineId;

    private String fieldName;

    private String oldValue;

    private String newValue;

    private String reason;

    private UUID changedBy;

    private Instant changedAt;

    protected LoanDocumentChange() {}

    public static LoanDocumentChange of(
            UUID loanId, UUID lineId, String fieldName, Object oldValue, Object newValue, String reason, UUID actorId) {
        LoanDocumentChange change = new LoanDocumentChange();
        change.loanId = loanId;
        change.lineId = lineId;
        change.fieldName = fieldName;
        change.oldValue = oldValue == null ? null : oldValue.toString();
        change.newValue = newValue == null ? null : newValue.toString();
        change.reason = reason;
        change.changedBy = actorId;
        change.changedAt = Instant.now();
        return change;
    }
}
