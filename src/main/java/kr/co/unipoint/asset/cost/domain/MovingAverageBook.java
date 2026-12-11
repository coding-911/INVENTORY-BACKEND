package kr.co.unipoint.asset.cost.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 제품별 이동평균 단가 장부 (재고 원장 처리 규칙 14절, #80·#81). 자사 소유 원장 행을 처리 묶음 순서대로 넣으면 제품마다 단가를 아는 수량·금액을 쌓고, 단가를
 * 모르는 수량은 재고 자리(위치 × 재고 상태)마다 센다. 계산 결과는 저장하지 않는다(단가를 나중에 고칠 수 있다, #73). 취소된 행과 취소 행은 넣지 않는다(처리가
 * 없던 것으로 본다).
 *
 * <ul>
 *   <li>나가는 물건은 그때 평균으로 나간다. 시리얼 장비는 그 장비가 단가를 아는 것인지로 고르고, 수량 제품은 나가는 자리의 단가 모르는 것부터 뺀다(원가를 지어내지
 *       않는다).
 *   <li>들어오는 물건의 단가: 발주 입고는 발주 품목 단가, 초기 재고는 초기 재고 단가, 매입 전환은 전환한 매입 품목 단가, 발주 외 입고는 모름, 재고 조정 증가는
 *       그때 평균, 고객 반품·교체 회수는 나갈 때의 원가(장비는 그 장비, 수량은 그 매출 품목으로 나간 평균. 출고 기록이 없으면 직납 발주 단가).
 *   <li>그 밖의 처리(이동·검수 판정·수리·대여 출고·회수·현물 회수 등)는 같은 처리 묶음에서 나간 물건의 원가를 그대로 옮긴다. 같은 장비 → 같은 제품 → 다른 제품
 *       (승인된 동급 모델) 순으로 짝짓는다.
 * </ul>
 */
public final class MovingAverageBook {

    private static final int SCALE = 10;

    private final Map<UUID, Pool> pools = new HashMap<>();
    /** 장비 → 단가(들어온 뒤면 들어온 단가, 나간 뒤면 나갈 때 원가). 값 null은 모름. */
    private final Map<UUID, BigDecimal> equipmentCosts = new HashMap<>();
    /** 거래 품목(매출 품목·대차 품목) → 그 품목으로 나간 물건. 고객 반품을 원래 원가로 받고 프로젝트 원가·차입 상환 원가를 내는 데 쓴다. */
    private final Map<UUID, Pool> issuedByLine = new HashMap<>();

    /**
     * 자사 소유 원장 행 하나.
     *
     * @param quantity 들어오면 +, 나가면 −
     * @param tradeLineId 원장 행의 거래 품목(출고·반품은 매출 품목, 차입 상환은 대차 품목)
     * @param price 원화 단가. 발주 입고·초기 재고·매입 전환은 그 단가(없으면 모름), 고객 반품·교체 회수는 출고 기록이 없을 때 쓸 직납 발주 단가. 그 밖에는 쓰지
     *     않는다
     */
    public record Movement(
            String transactionType,
            UUID productId,
            UUID locationId,
            String stockCondition,
            int quantity,
            UUID equipmentId,
            UUID tradeLineId,
            BigDecimal price) {

        Place place() {
            return new Place(locationId, stockCondition);
        }
    }

    /** 처리 묶음 하나의 자사 소유 행을 넣는다. 나가는 행을 먼저, 들어오는 행을 다음에 처리한다. */
    public void post(List<Movement> transaction) {
        List<Unit> carried = new ArrayList<>();
        for (Movement out : transaction) {
            if (out.quantity() < 0) {
                takeOut(out, carried);
            }
        }
        for (Movement in : transaction) {
            if (in.quantity() > 0) {
                bringIn(in, carried);
            }
        }
    }

    /** 단가를 아는 재고의 원화 이동평균 단가. 단가를 아는 재고가 없으면 null. */
    public BigDecimal average(UUID productId) {
        Pool pool = pools.get(productId);
        return pool == null ? null : pool.average();
    }

    /** 이 거래 품목(매출 품목·대차 품목)으로 지금까지 나간 물건. 들어온 것(반품)은 빼지 않는다. 나간 것이 없으면 모두 0. */
    public Issued issued(UUID lineId) {
        Pool pool = issuedByLine.get(lineId);
        if (pool == null) {
            return new Issued(0, BigDecimal.ZERO, 0);
        }
        int unknown = pool.unknown.values().stream().mapToInt(Integer::intValue).sum();
        return new Issued(pool.knownQuantity, pool.knownValue, unknown);
    }

    /**
     * 한 거래 품목으로 나간 물건.
     *
     * @param knownValue 단가를 아는 수량의 원가 합
     */
    public record Issued(int knownQuantity, BigDecimal knownValue, int unknownQuantity) {

        /** 단가를 아는 것의 평균 단가. 없으면 null. */
        public BigDecimal average() {
            return knownQuantity <= 0
                    ? null
                    : knownValue.divide(BigDecimal.valueOf(knownQuantity), SCALE, RoundingMode.HALF_UP);
        }
    }

    /** 고른 위치들(모든 재고 상태)에 있는 단가 모르는 수량. */
    public int unknownQuantity(UUID productId, Collection<UUID> locationIds) {
        Pool pool = pools.get(productId);
        if (pool == null) {
            return 0;
        }
        return pool.unknown.entrySet().stream()
                .filter(e -> locationIds.contains(e.getKey().locationId()))
                .mapToInt(e -> Math.max(e.getValue(), 0))
                .sum();
    }

    private void takeOut(Movement out, List<Unit> carried) {
        Pool pool = pools.computeIfAbsent(out.productId(), id -> new Pool());
        Boolean knownEquipment = out.equipmentId() == null ? null : equipmentCosts.get(out.equipmentId()) != null;
        for (Part part : pool.take(-out.quantity(), out.place(), knownEquipment)) {
            carried.add(new Unit(out.productId(), out.equipmentId(), part.quantity(), part.unitCost()));
            if (out.tradeLineId() != null) {
                issuedByLine
                        .computeIfAbsent(out.tradeLineId(), id -> new Pool())
                        .add(part, out.place());
            }
            if (out.equipmentId() != null) {
                equipmentCosts.put(out.equipmentId(), part.unitCost());
            }
        }
    }

    private void bringIn(Movement in, List<Unit> carried) {
        List<Part> parts = switch (in.transactionType()) {
            case "OPENING", "RECEIPT", "OWNERSHIP_TRANSFER" -> List.of(new Part(in.quantity(), in.price()));
            case "UNPLANNED_RECEIPT" -> List.of(new Part(in.quantity(), null));
            case "ADJUSTMENT" -> List.of(new Part(in.quantity(), average(in.productId())));
            case "CUSTOMER_RETURN", "EXCHANGE" -> List.of(new Part(in.quantity(), returnedCost(in)));
            default -> fromCarried(in, carried);
        };
        Pool pool = pools.computeIfAbsent(in.productId(), id -> new Pool());
        for (Part part : parts) {
            pool.add(part, in.place());
            if (in.equipmentId() != null) {
                equipmentCosts.put(in.equipmentId(), part.unitCost());
            }
        }
    }

    private BigDecimal returnedCost(Movement in) {
        if (in.equipmentId() != null) {
            return equipmentCosts.containsKey(in.equipmentId()) ? equipmentCosts.get(in.equipmentId()) : in.price();
        }
        Pool issued = in.tradeLineId() == null ? null : issuedByLine.get(in.tradeLineId());
        return issued == null ? in.price() : issued.average();
    }

    private static List<Part> fromCarried(Movement in, List<Unit> carried) {
        List<Part> parts = new ArrayList<>();
        int need = in.quantity();
        if (in.equipmentId() != null) {
            need = consume(carried, u -> in.equipmentId().equals(u.equipmentId), need, parts);
        }
        need = consume(carried, u -> u.productId.equals(in.productId()), need, parts);
        need = consume(carried, u -> true, need, parts);
        if (need > 0) {
            parts.add(new Part(need, null));
        }
        return parts;
    }

    private static int consume(List<Unit> carried, Predicate<Unit> match, int need, List<Part> parts) {
        for (Unit unit : carried) {
            if (need == 0) {
                break;
            }
            if (unit.remaining > 0 && match.test(unit)) {
                int used = Math.min(need, unit.remaining);
                unit.remaining -= used;
                need -= used;
                parts.add(new Part(used, unit.unitCost));
            }
        }
        return need;
    }

    /** 재고 자리: 위치 × 재고 상태. */
    private record Place(UUID locationId, String stockCondition) {}

    /** @param unitCost null이면 단가 모름 */
    private record Part(int quantity, BigDecimal unitCost) {}

    /** 같은 처리 묶음에서 나간 물건. 들어오는 행이 원가를 이어받는다. */
    private static final class Unit {

        final UUID productId;
        final UUID equipmentId;
        final BigDecimal unitCost;
        int remaining;

        Unit(UUID productId, UUID equipmentId, int quantity, BigDecimal unitCost) {
            this.productId = productId;
            this.equipmentId = equipmentId;
            this.remaining = quantity;
            this.unitCost = unitCost;
        }
    }

    /** 단가를 아는 수량·금액과 자리마다 단가를 모르는 수량. */
    private static final class Pool {

        int knownQuantity;
        BigDecimal knownValue = BigDecimal.ZERO;
        final Map<Place, Integer> unknown = new HashMap<>();

        BigDecimal average() {
            return knownQuantity <= 0
                    ? null
                    : knownValue.divide(BigDecimal.valueOf(knownQuantity), SCALE, RoundingMode.HALF_UP);
        }

        void add(Part part, Place place) {
            if (part.unitCost() == null) {
                unknown.merge(place, part.quantity(), Integer::sum);
            } else {
                knownQuantity += part.quantity();
                knownValue = knownValue.add(part.unitCost().multiply(BigDecimal.valueOf(part.quantity())));
            }
        }

        /**
         * place에서 count개를 뺀다. 장비면 그 장비가 단가를 아는지로, 수량 제품이면 그 자리의 모르는 것부터. 단가 아는 재고가 모자라면 모르는 것으로 빼고, 그
         * 자리의 모르는 수량이 음수가 되면 어긋난 원장이다(평가에서는 0으로 본다).
         *
         * @param knownEquipment 장비가 아니면 null
         */
        List<Part> take(int count, Place place, Boolean knownEquipment) {
            int availableKnown = Math.max(knownQuantity, 0);
            int known = knownEquipment != null
                    ? (knownEquipment ? Math.min(count, availableKnown) : 0)
                    : Math.min(Math.max(count - Math.max(unknown.getOrDefault(place, 0), 0), 0), availableKnown);
            int unknownCount = count - known;
            List<Part> parts = new ArrayList<>(2);
            if (known > 0) {
                BigDecimal value = known == knownQuantity
                        ? knownValue
                        : knownValue
                                .multiply(BigDecimal.valueOf(known))
                                .divide(BigDecimal.valueOf(knownQuantity), SCALE, RoundingMode.HALF_UP);
                knownQuantity -= known;
                knownValue = knownQuantity == 0 ? BigDecimal.ZERO : knownValue.subtract(value);
                parts.add(new Part(known, value.divide(BigDecimal.valueOf(known), SCALE, RoundingMode.HALF_UP)));
            }
            if (unknownCount > 0) {
                unknown.merge(place, -unknownCount, Integer::sum);
                parts.add(new Part(unknownCount, null));
            }
            return parts;
        }
    }
}
