package kr.co.unipoint.asset.project.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** 문서 변경 이력 한 건 ({@code project.trade_document_changes}, 테이블 정의서 5.6). 확정 뒤 수정·기준일 이전 처리·취소·잔량 마감·삭제·복구를 남긴다. 고치지 않는다. */
@Entity
@Table(schema = "project", name = "trade_document_changes")
public class TradeDocumentChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private UUID documentId;

    private UUID lineId;

    private String fieldName;

    private String oldValue;

    private String newValue;

    private String reason;

    private UUID changedBy;

    private Instant changedAt;

    protected TradeDocumentChange() {}

    public static TradeDocumentChange of(
            UUID documentId, UUID lineId, String fieldName, Object oldValue, Object newValue, UUID actorId) {
        return of(documentId, lineId, fieldName, oldValue, newValue, null, actorId);
    }

    /** 사유가 있는 변경(취소·잔량 마감). */
    public static TradeDocumentChange of(
            UUID documentId,
            UUID lineId,
            String fieldName,
            Object oldValue,
            Object newValue,
            String reason,
            UUID actorId) {
        TradeDocumentChange change = new TradeDocumentChange();
        change.reason = reason;
        change.documentId = documentId;
        change.lineId = lineId;
        change.fieldName = fieldName;
        change.oldValue = oldValue == null ? null : oldValue.toString();
        change.newValue = newValue == null ? null : newValue.toString();
        change.changedBy = actorId;
        change.changedAt = Instant.now();
        return change;
    }
}
