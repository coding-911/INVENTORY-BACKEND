package kr.co.unipoint.asset.loan.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 대차 품목 ({@code loan.loan_lines}, 테이블 정의서 5.9). 문서({@link LoanDocument})를 거쳐서만 만들고 바꾼다. 잔량 = 수량 − 정산 수량. 받은·내보낸
 * 수량은 차입 받기·차입 직납·대여 출고·대차에 연결한 초기 재고가 올리고 그 취소가 내린다(#89). 뺀 줄은 지우지 않고 표시한다(변경 이력이 가리키므로). 뺀 줄의 번호는 다시 쓰지 않는다.
 */
@Entity
@Table(schema = "loan", name = "loan_lines")
@SQLRestriction("deleted_at IS NULL")
public class LoanLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private int lineNo;

    private UUID productId;

    private int quantity;

    private int movedQuantity;

    private int settledQuantity;

    private UUID equipmentId;

    private String note;

    private Instant deletedAt;

    private UUID deletedBy;

    protected LoanLine() {}

    static LoanLine create(int lineNo, LoanLineFields fields) {
        LoanLine line = new LoanLine();
        line.lineNo = lineNo;
        line.productId = fields.productId();
        line.quantity = fields.quantity();
        line.note = LoanDocument.blankToNull(fields.note());
        return line;
    }

    void change(LoanLineFields fields) {
        this.productId = fields.productId();
        this.quantity = fields.quantity();
        this.note = LoanDocument.blankToNull(fields.note());
    }

    void delete(UUID actorId) {
        this.deletedAt = Instant.now();
        this.deletedBy = actorId;
    }

    /** 받거나 내보낼 수 있는 남은 수량: 수량 − 받은·내보낸 수량. */
    public int movableQuantity() {
        return quantity - movedQuantity;
    }

    /** 받은·내보낸 수량을 {@code delta}만큼 바꾼다. 남은 수량·정산 수량 검사는 서비스가 한다(DB {@code ck_loan_lines_3}이 마지막으로 막는다). */
    void move(int delta) {
        this.movedQuantity += delta;
    }

    /** 정산할 수 있는 남은 수량: 받은·내보낸 수량 − 정산 수량(점검 C15). */
    public int settlableQuantity() {
        return movedQuantity - settledQuantity;
    }

    /** 정산 수량을 {@code delta}만큼 바꾼다(정산·그 취소). 검사는 서비스가 한다(DB {@code ck_loan_lines_2}·{@code ck_loan_lines_4}가 마지막으로 막는다). */
    void settle(int delta) {
        this.settledQuantity += delta;
    }

    /** 모두 정산했는지. */
    boolean settled() {
        return settledQuantity == quantity;
    }

    public int movedQuantity() {
        return movedQuantity;
    }

    public int settledQuantity() {
        return settledQuantity;
    }

    /** 받았거나 내보냈거나 정산한 것이 있는지. 있으면 제품을 바꾸거나 뺄 수 없다. */
    public boolean hasMovement() {
        return movedQuantity > 0 || settledQuantity > 0;
    }

    /** 줄일 수 있는 가장 작은 수량: 받은·내보낸 수량과 정산 수량 중 큰 것. */
    public int minimumQuantity() {
        return Math.max(movedQuantity, settledQuantity);
    }

    public UUID id() {
        return id;
    }

    public int lineNo() {
        return lineNo;
    }

    public UUID productId() {
        return productId;
    }

    public int quantity() {
        return quantity;
    }

    public String note() {
        return note;
    }

    boolean deleted() {
        return deletedAt != null;
    }
}
