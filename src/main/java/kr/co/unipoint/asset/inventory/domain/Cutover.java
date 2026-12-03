package kr.co.unipoint.asset.inventory.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;

/**
 * 기준일 ({@code inventory.cutover}, 한 행, 확정 사항 #53, INV-58). 초기 재고를 넣기 전에 정하고, 초기 재고는 모두 이 날짜다. 잠겼는지(초기 재고·기준일
 * 이전 납품 장비·마감된 달)는 서비스가 본다.
 */
@Entity
@Table(schema = "inventory", name = "cutover")
public class Cutover {

    @Id
    private short id;

    private LocalDate cutoverDate;

    private UUID setBy;

    private Instant setAt;

    @Version
    private int version;

    protected Cutover() {}

    /** 받은 version이 지금과 다르면 409 {@code VERSION_CONFLICT}(API 명세서 1.6). */
    public void checkVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        }
    }

    public void set(LocalDate date, UUID actorId) {
        this.cutoverDate = date;
        this.setBy = actorId;
        this.setAt = Instant.now();
    }

    /** 아직 정하지 않았으면 null. */
    public LocalDate cutoverDate() {
        return cutoverDate;
    }
}
