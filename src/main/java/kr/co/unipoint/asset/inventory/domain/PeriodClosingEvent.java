package kr.co.unipoint.asset.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** 마감·해제 이력 ({@code inventory.period_closing_events}). 넣기만 한다. 해제는 사유가 있다(#17). */
@Entity
@Table(schema = "inventory", name = "period_closing_events")
public class PeriodClosingEvent {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 7)
    private String period;

    private String action;

    private String reason;

    private UUID actedBy;

    private Instant actedAt;

    protected PeriodClosingEvent() {}

    private PeriodClosingEvent(YearMonth period, String action, String reason, UUID actedBy) {
        this.period = period.toString();
        this.action = action;
        this.reason = reason;
        this.actedBy = actedBy;
        this.actedAt = Instant.now();
    }

    public static PeriodClosingEvent close(YearMonth period, UUID actorId) {
        return new PeriodClosingEvent(period, "CLOSE", null, actorId);
    }

    /** @param reason 비어 있지 않음 */
    public static PeriodClosingEvent reopen(YearMonth period, String reason, UUID actorId) {
        return new PeriodClosingEvent(period, "REOPEN", reason.strip(), actorId);
    }
}
