package kr.co.unipoint.asset.cost.domain;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** 월 마감 평가액 저장소 ({@code cost.closing_valuations}, CO7). 구현은 {@code infrastructure/persistence}. */
public interface ClosingValuations {

    /** 마감 한 번의 평가액을 넣는다. 해제한 뒤 다시 마감하면 새 버전으로 넣고 앞 버전은 남긴다. */
    void save(YearMonth period, int snapshotVersion, List<Row> rows);

    /**
     * 제품 × 위치 한 줄.
     *
     * @param quantity 그달 말일의 자사 소유 수량(0은 넣지 않는다)
     * @param unknownQuantity 그중 단가 모르는 수량
     * @param movingAverageKrw 제품의 원화 이동평균. 단가 아는 재고가 없으면 null
     */
    record Row(UUID productId, UUID locationId, int quantity, int unknownQuantity, BigDecimal movingAverageKrw) {}
}
