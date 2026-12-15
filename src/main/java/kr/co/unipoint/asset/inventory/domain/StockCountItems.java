package kr.co.unipoint.asset.inventory.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 실사의 범위({@code stock_count_scopes})·품목({@code stock_count_lines})·시리얼 대조({@code stock_count_serials}) 저장 (테이블 정의서 4.5). 여러
 * 행을 묶어 읽고 쓴다. 구현은 {@code infrastructure/persistence}. 모두 실사 행을 잠근 트랜잭션 안에서 부른다.
 */
public interface StockCountItems {

    void saveScopes(UUID countId, List<Scope> scopes);

    List<Scope> scopes(UUID countId);

    /** 실사 시작을 한 번에 하나씩 하게 한다(트랜잭션 끝까지). 범위가 겹치는 두 실사가 동시에 시작되지 않는다. */
    void serializeStarts();

    /** 이 범위와 겹치는 진행 중·승인 대기 실사의 번호(INV-48). {@code exceptCountId}는 빼고 본다. */
    List<String> overlappingCounts(List<Scope> scopes, UUID exceptCountId);

    /**
     * 실사 범위 안 자사 창고 위치의 현재 재고 행을 재고 키 순서로 잠그고(FOR UPDATE) 수량이 있는 것을 준다. 시작할 때 장부 수량을 적는 동안 처리가 끼어들지 않는다.
     */
    Map<StockKey, Integer> lockBook(UUID countId);

    /** 품목을 넣는다. 결과는 재고 키 → 품목 id. */
    Map<StockKey, UUID> insertLines(UUID countId, List<NewLine> lines);

    /** 품목. 재고 키 순서. */
    List<Line> lines(UUID countId);

    /** 입력한 수량을 적는다. */
    void updateCounts(List<Count> counts);

    /** 이 품목들의 시리얼 대조를 모두 지우고 새로 넣는다. */
    void replaceSerials(UUID countId, Collection<UUID> lineIds, List<Serial> serials);

    /** 시리얼 대조. 품목·결과·시리얼 순서. */
    List<Serial> serials(UUID countId);

    /**
     * 처리가 바꾼 재고 키 중 진행 중·승인 대기 실사의 범위에 드는 자사 창고 위치 키. 실사 잠금 예외({@code RECORD_CORRECT}, #31)로 처리했을 때 쓴다.
     */
    List<Covered> covering(Collection<StockKey> keys);

    /** 주어진 키 중 이 실사 범위 안 자사 창고 위치인 것. */
    Set<StockKey> covered(UUID countId, Collection<StockKey> keys);

    /** 품목의 장부 수량에 더한다. 품목이 없으면 그 수량으로 만든다. */
    void addToBook(UUID countId, StockKey key, int delta);

    /** 이 제품들의 입력 수량·다시 셈 표시·시리얼 대조를 비운다(#85: 예외 처리한 제품은 다시 센다). */
    void clearCounts(UUID countId, Collection<UUID> productIds);

    /**
     * 진행 중·승인 대기 실사를 잠그고 세는 중으로 둔다. version을 올려 그 전에 읽은 내용으로 저장하지 못하게 한다.
     *
     * @return 그 사이 끝났거나 취소됐으면 false
     */
    boolean reopen(UUID countId);

    /**
     * 범위 한 줄: (창고·위치·전체) × (품목군·제품·전체). 창고·품목군은 고른 그대로 두고 잠금·시작 때 위치의 창고·제품의 품목군으로 맞춘다(재고 원장 처리 규칙
     * 12.1 ①). 창고와 위치, 품목군과 제품은 하나만이고 네 칸이 다 비지는 않는다.
     */
    record Scope(UUID warehouseId, UUID locationId, UUID categoryId, UUID productId) {}

    record NewLine(StockKey key, int bookQuantity) {}

    /** @param countedQuantity 아직 안 셌으면 null */
    record Line(UUID id, StockKey key, int bookQuantity, Integer countedQuantity, boolean recounted, String note) {}

    record Count(UUID lineId, int countedQuantity, boolean recounted, String note) {}

    /**
     * 시리얼 대조 한 줄.
     *
     * @param serialNo 미확인 장비·읽지 못한 시리얼은 빈 문자열
     * @param equipmentId 장부에 있던 장비. 실물에만 있으면 null
     */
    record Serial(UUID lineId, String serialNo, UUID equipmentId, SerialResult result) {}

    /** 대조 결과 (재고 원장 처리 규칙 12.2). */
    enum SerialResult {
        MATCHED,
        MISSING,
        UNEXPECTED
    }

    record Covered(UUID countId, StockKey key) {}
}
