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

/**
 * 월 마감 ({@code inventory.period_closings}, 달마다 한 행, INV-45). 처음 마감할 때 행을 만든다. 행이 없는 달은 열린 달이다. 마감·해제 순서(앞 달부터
 * 마감, 뒤 달부터 해제)와 막는 조건은 서비스가 본다.
 */
@Entity
@Table(schema = "inventory", name = "period_closings")
public class PeriodClosing {

    private static final String OPEN = "OPEN";
    private static final String CLOSED = "CLOSED";

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 7)
    private String period;

    private String status;

    private Instant closedAt;

    private UUID closedBy;

    private int snapshotVersion;

    protected PeriodClosing() {}

    /** 아직 한 번도 마감하지 않은 달. */
    public static PeriodClosing open(YearMonth period) {
        PeriodClosing closing = new PeriodClosing();
        closing.period = period.toString();
        closing.status = OPEN;
        return closing;
    }

    /**
     * 마감한다. 스냅샷 버전을 하나 올리고 그 버전을 준다(다시 마감하면 새 버전, 이전 버전은 보관한다).
     *
     * @return 이번 마감의 스냅샷 버전
     */
    public int close(UUID actorId) {
        this.status = CLOSED;
        this.closedAt = Instant.now();
        this.closedBy = actorId;
        this.snapshotVersion++;
        return snapshotVersion;
    }

    /** 마감을 푼다. 마감 시각·마감자는 비우고(이력은 마감·해제 이력에 남는다) 스냅샷 버전은 그대로 둔다. */
    public void reopen() {
        this.status = OPEN;
        this.closedAt = null;
        this.closedBy = null;
    }

    public boolean closed() {
        return CLOSED.equals(status);
    }

    public YearMonth period() {
        return YearMonth.parse(period);
    }
}
