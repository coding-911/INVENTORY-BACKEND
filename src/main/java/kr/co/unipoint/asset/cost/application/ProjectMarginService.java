package kr.co.unipoint.asset.cost.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.AllocatedRow;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.DirectRow;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.EquipmentCost;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.ExchangeRow;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.IssueRow;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.SettlementRow;
import kr.co.unipoint.asset.cost.application.ProjectMarginQueries.TradeLine;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.ActualCost;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.AllocatedStock;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Product;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.ProductMargin;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Purchase;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.PurchaseLine;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Sales;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.SalesLine;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Summary;
import kr.co.unipoint.asset.cost.application.ProjectMarginView.Warning;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook;
import kr.co.unipoint.asset.cost.domain.MovingAverageBook.Issued;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 프로젝트 금액·마진 (API 목록 "프로젝트 금액·마진", 재고 원장 처리 규칙 14절, #79·#80). 권한은 컨트롤러가 본다. 저장하지 않고 볼 때마다 계산한다(단가를
 * 나중에 고칠 수 있다, #73).
 *
 * <ul>
 *   <li>예정: 매출 = 매출 문서(수량 − 마감 수량) × 판매 단가. 원가 = 매입·선발주 문서(수량 − 마감 수량) × 매입 단가 + 이 프로젝트에 배정한 재고 + 부대비용.
 *       배정 재고 중 이 프로젝트의 매입·선발주에서 온 것은 매입 금액에 이미 있어 빼고, 다른 발주의 예정 물량은 그 발주 단가, 보유 재고는 장비면 그 장비의 원가·수량
 *       품목이면 오늘 이동평균으로 평가한다.
 *   <li>실제: 매출 = (기준일 이전 처리 + 납품 − 반품) × 판매 단가. 원가 = 나간 물건의 원가 + 부대비용. 창고 경유 매출 품목은 출고·반품 원장(수량 품목은 출고
 *       때 이동평균, 시리얼은 그 장비의 원가), 현장 직납 품목은 납품 회차(직납 발주 단가), 교체는 회수 장비 원가를 빼고 교체 장비 원가를 더한다. 빌려 온 물건은
 *       정산 방식별(13.2: 매입 전환 = 전환 단가, 현물 상환 = 내준 물건의 원가, 정산 전 = 모름).
 *   <li>원가를 모르면 금액에 넣지 않고 수량·경고로 준다. 부대비용은 프로젝트 합계에만 넣는다. 대여 수익(대여료)은 넣지 않는다.
 * </ul>
 */
@Service
public class ProjectMarginService {

    static final String COST_UNKNOWN = "COST_UNKNOWN";
    static final String PRICE_MISSING = "PRICE_MISSING";

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final ProjectMarginQueries queries;
    private final LedgerReplay ledger;
    private final Clock clock;

    ProjectMarginService(ProjectMarginQueries queries, LedgerReplay ledger, Clock clock) {
        this.queries = queries;
        this.ledger = ledger;
        this.clock = clock;
    }

    /** 없거나 삭제된 프로젝트면 404. 원장 읽기와 문서·배정 읽기가 같은 시점을 보도록 REPEATABLE READ로 읽는다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ProjectMarginView margin(UUID projectId) {
        if (!queries.exists(projectId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return new Calculation(projectId).run();
    }

    /** 한 번의 계산. 제품별로 모은다. */
    private final class Calculation {

        private final UUID projectId;
        private final MovingAverageBook book = new MovingAverageBook();
        private final Map<UUID, Totals> byProduct = new LinkedHashMap<>();
        private final List<PendingWarning> priceWarnings = new ArrayList<>();
        private Map<UUID, EquipmentCost> equipment = Map.of();
        private Map<UUID, UnitCost> loanCosts = Map.of();

        Calculation(UUID projectId) {
            this.projectId = projectId;
        }

        ProjectMarginView run() {
            ledger.replay(LocalDate.now(clock), book::post);
            List<TradeLine> lines = queries.tradeLines(projectId);
            List<AllocatedRow> allocations = queries.allocations(projectId).stream()
                    .filter(a -> a.quantity() > 0)
                    .toList();
            List<IssueRow> issues = queries.warehouseIssues(projectId);
            List<DirectRow> directs = queries.directDeliveries(projectId);
            List<ExchangeRow> exchanges = queries.exchanges(projectId);
            resolveEquipment(allocations, issues, directs, exchanges);

            Set<UUID> ownPurchaseLines = new HashSet<>();
            Map<UUID, Integer> accounted = new HashMap<>();
            for (TradeLine line : lines) {
                if (line.tradeType().equals("SALES")) {
                    sales(line);
                } else {
                    ownPurchaseLines.add(line.id());
                    purchase(line);
                }
            }
            for (AllocatedRow a : allocations) {
                if (a.sourceTradeLineId() == null || !ownPurchaseLines.contains(a.sourceTradeLineId())) {
                    allocated(a);
                }
            }
            warehouse(issues, accounted);
            for (DirectRow d : directs) {
                direct(d);
                accounted.merge(d.salesLineId(), d.quantity(), Integer::sum);
            }
            for (TradeLine line : lines) {
                if (line.tradeType().equals("SALES")) {
                    unaccounted(line, accounted.getOrDefault(line.id(), 0));
                }
            }
            exchanges.forEach(this::exchange);
            return view(queries.extraCosts(projectId));
        }

        private Totals totals(UUID productId) {
            return byProduct.computeIfAbsent(productId, id -> new Totals());
        }

        private void sales(TradeLine line) {
            Totals t = totals(line.productId());
            int quantity = line.quantity() - line.closedQuantity();
            int delivered = line.openingFulfilledQuantity() + line.fulfilledQuantity();
            BigDecimal price = line.unitPriceKrw();
            BigDecimal amount = price == null ? null : won(price, quantity);
            BigDecimal deliveredAmount = price == null ? null : won(price, delivered);
            if (price == null) {
                priceWarnings.add(new PendingWarning(line.productId(), "매출 " + document(line) + " 단가 없음"));
            }
            t.salesQuantity += quantity;
            t.salesAmount = t.salesAmount.add(amount == null ? ZERO : amount);
            t.deliveredQuantity += delivered;
            t.deliveredAmount = t.deliveredAmount.add(deliveredAmount == null ? ZERO : deliveredAmount);
            t.salesLines.add(new SalesLine(
                    line.id(),
                    line.documentId(),
                    line.documentNo(),
                    line.lineNo(),
                    quantity,
                    delivered,
                    price,
                    amount,
                    deliveredAmount));
        }

        private void purchase(TradeLine line) {
            Totals t = totals(line.productId());
            int quantity = line.quantity() - line.closedQuantity();
            BigDecimal price = line.unitPriceKrw();
            BigDecimal amount = price == null ? null : won(price, quantity);
            if (price == null) {
                priceWarnings.add(new PendingWarning(line.productId(), "매입 " + document(line) + " 단가 없음"));
                t.purchaseUnknown += quantity;
            }
            t.purchaseQuantity += quantity;
            t.purchaseAmount = t.purchaseAmount.add(amount == null ? ZERO : amount);
            t.purchaseLines.add(new PurchaseLine(
                    line.id(),
                    line.documentId(),
                    line.documentNo(),
                    line.tradeType(),
                    line.lineNo(),
                    quantity,
                    price,
                    amount));
        }

        /** 이 프로젝트의 매입·선발주에서 오지 않은 배정. */
        private void allocated(AllocatedRow a) {
            Totals t = totals(a.productId());
            t.allocatedQuantity += a.quantity();
            UnitCost cost;
            if (a.sourceTradeLineId() != null) {
                cost = a.sourcePriceKrw() == null
                        ? UnitCost.unknown("다른 발주에서 배정한 물량의 발주 단가 없음")
                        : UnitCost.known(a.sourcePriceKrw(), "SERIAL_RECEIPT");
            } else if ("THIRD_PARTY".equals(a.ownerType())) {
                cost = UnitCost.unknown("빌려 온 재고를 배정함(원가는 정산 뒤 실제 원가로)");
            } else if (a.equipmentId() != null) {
                cost = equipmentCost(a.equipmentId());
            } else {
                BigDecimal average = book.average(a.productId());
                cost = average == null
                        ? UnitCost.unknown("배정한 보유 재고의 이동평균 단가 없음")
                        : UnitCost.known(average, "MOVING_AVERAGE");
            }
            if (cost.price() == null) {
                t.allocatedUnknown += a.quantity();
                t.unknownCauses.merge(cost.cause(), a.quantity(), Integer::sum);
            } else {
                t.allocatedAmount = t.allocatedAmount.add(won(cost.price(), a.quantity()));
            }
        }

        /**
         * 창고 경유 매출 품목의 출고·반품. 시리얼은 장비마다 그 장비의 원가, 수량 품목 자사 소유분은 그 매출 품목으로 나간 이동평균(반품은 같은 평균으로 돌아온다),
         * 빌려 온 수량 품목은 어느 대차 품목인지 알 수 없어 모름.
         */
        private void warehouse(List<IssueRow> issues, Map<UUID, Integer> accounted) {
            Map<UUID, Integer> ownQuantity = new LinkedHashMap<>();
            Map<UUID, UUID> productOfLine = new HashMap<>();
            Map<UUID, Integer> netByEquipment = new LinkedHashMap<>();
            Map<UUID, UUID> productOfEquipment = new HashMap<>();
            for (IssueRow row : issues) {
                accounted.merge(row.salesLineId(), row.quantity(), Integer::sum);
                if (row.equipmentId() != null) {
                    netByEquipment.merge(row.equipmentId(), row.quantity(), Integer::sum);
                    productOfEquipment.put(row.equipmentId(), row.productId());
                } else if ("OWN".equals(row.ownerType())) {
                    ownQuantity.merge(row.salesLineId(), row.quantity(), Integer::sum);
                    productOfLine.put(row.salesLineId(), row.productId());
                } else {
                    totals(row.productId()).actual(row.quantity(), UnitCost.unknown("빌려 온 재고(수량 품목)를 출고함"));
                }
            }
            netByEquipment.forEach((equipmentId, net) -> {
                if (net != 0) {
                    totals(productOfEquipment.get(equipmentId)).actual(net, equipmentCost(equipmentId));
                }
            });
            ownQuantity.forEach((salesLineId, net) -> {
                if (net <= 0) {
                    return;
                }
                Totals t = totals(productOfLine.get(salesLineId));
                Issued issued = book.issued(salesLineId);
                BigDecimal average = issued.average();
                int unknown = average == null ? net : Math.min(issued.unknownQuantity(), net);
                if (unknown > 0) {
                    t.actual(unknown, UnitCost.unknown("단가를 모르는 재고에서 출고함"));
                }
                if (net > unknown) {
                    t.actual(net - unknown, UnitCost.known(average, "MOVING_AVERAGE"));
                }
            });
        }

        private void direct(DirectRow row) {
            UnitCost cost;
            if (row.purchaseLineId() != null) {
                cost = row.purchasePriceKrw() == null
                        ? UnitCost.unknown("직납 발주 품목의 단가 없음")
                        : UnitCost.known(row.purchasePriceKrw(), "DIRECT");
            } else {
                cost = loanCost(row.loanLineId());
            }
            totals(row.productId()).actual(row.quantity(), cost);
        }

        /** 납품한 수량 중 원장·납품 회차로 원가를 찾지 못한 것(기준일 이전 처리, 대여 전환 매출 등). */
        private void unaccounted(TradeLine line, int accounted) {
            int delivered = line.openingFulfilledQuantity() + line.fulfilledQuantity();
            int gap = delivered - Math.max(accounted, 0);
            if (gap <= 0) {
                return;
            }
            int opening = Math.min(gap, line.openingFulfilledQuantity());
            Totals t = totals(line.productId());
            if (opening > 0) {
                t.actual(opening, UnitCost.unknown("기준일 이전 납품"));
            }
            if (gap > opening) {
                t.actual(gap - opening, UnitCost.unknown("출고·직납 기록이 없는 납품(대여 전환 등)"));
            }
        }

        /** 매출은 그대로, 회수한 장비의 원가를 빼고 교체 장비의 원가를 더한다. 수량은 그대로다. */
        private void exchange(ExchangeRow row) {
            Totals t = totals(row.productId());
            t.remove(equipmentCost(row.returnedEquipmentId()));
            t.add(equipmentCost(row.replacementEquipmentId()));
        }

        private void resolveEquipment(
                List<AllocatedRow> allocations,
                List<IssueRow> issues,
                List<DirectRow> directs,
                List<ExchangeRow> exchanges) {
            Set<UUID> ids = new HashSet<>();
            allocations.stream()
                    .filter(a -> a.equipmentId() != null && a.sourceTradeLineId() == null)
                    .forEach(a -> ids.add(a.equipmentId()));
            issues.stream().filter(i -> i.equipmentId() != null).forEach(i -> ids.add(i.equipmentId()));
            exchanges.forEach(e -> {
                ids.add(e.returnedEquipmentId());
                ids.add(e.replacementEquipmentId());
            });
            equipment = new HashMap<>(ids.isEmpty() ? Map.of() : queries.equipmentCosts(ids));
            Set<UUID> loanLines = new HashSet<>();
            equipment.values().stream()
                    .filter(c -> c.basis() == null && c.loanLineId() != null)
                    .forEach(c -> loanLines.add(c.loanLineId()));
            directs.stream().filter(d -> d.loanLineId() != null).forEach(d -> loanLines.add(d.loanLineId()));
            if (loanLines.isEmpty()) {
                return;
            }
            List<SettlementRow> settlements = queries.settlements(loanLines);
            Set<UUID> repaid = new HashSet<>();
            settlements.stream()
                    .filter(s -> s.equipmentId() != null && !equipment.containsKey(s.equipmentId()))
                    .forEach(s -> repaid.add(s.equipmentId()));
            if (!repaid.isEmpty()) {
                equipment.putAll(queries.equipmentCosts(repaid));
            }
            Map<UUID, List<SettlementRow>> byLine = new HashMap<>();
            settlements.forEach(s -> byLine.computeIfAbsent(s.loanLineId(), id -> new ArrayList<>())
                    .add(s));
            Map<UUID, UnitCost> costs = new HashMap<>();
            for (UUID line : loanLines) {
                costs.put(line, settled(line, byLine.getOrDefault(line, List.of())));
            }
            loanCosts = costs;
        }

        /**
         * 빌려 온 대차 품목 한 개의 원가: 확정된 정산들의 단가를 아는 것의 평균. 매입 전환은 전환 단가, 현물 상환은 내준 물건의 원가(시리얼은 그 장비의 원가, 수량
         * 품목은 상환 때 이동평균). 정산 전이거나 정산 원가를 모르면 모름.
         */
        private UnitCost settled(UUID loanLineId, List<SettlementRow> settlements) {
            if (settlements.isEmpty()) {
                return UnitCost.unknown("빌려 온 물건의 정산 전");
            }
            int knownQuantity = 0;
            BigDecimal knownValue = BigDecimal.ZERO;
            Set<String> bases = new TreeSet<>();
            boolean repaidByQuantity = false;
            for (SettlementRow s : settlements) {
                if (s.method().equals("CONVERT")) {
                    if (s.convertPriceKrw() != null) {
                        knownQuantity += s.quantity();
                        knownValue = knownValue.add(s.convertPriceKrw().multiply(BigDecimal.valueOf(s.quantity())));
                        bases.add("LOAN_CONVERT");
                    }
                } else if (s.equipmentId() != null) {
                    UnitCost repaid = equipmentCost(s.equipmentId());
                    if (repaid.price() != null) {
                        knownQuantity += 1;
                        knownValue = knownValue.add(repaid.price());
                        bases.add("LOAN_REPAY");
                    }
                } else {
                    repaidByQuantity = true;
                }
            }
            if (repaidByQuantity) {
                Issued issued = book.issued(loanLineId);
                if (issued.knownQuantity() > 0) {
                    knownQuantity += issued.knownQuantity();
                    knownValue = knownValue.add(issued.knownValue());
                    bases.add("LOAN_REPAY");
                }
            }
            if (knownQuantity == 0) {
                return UnitCost.unknown("빌려 온 물건의 정산 원가를 모름");
            }
            return new UnitCost(
                    knownValue.divide(BigDecimal.valueOf(knownQuantity), 10, RoundingMode.HALF_UP),
                    List.copyOf(bases),
                    null);
        }

        private UnitCost loanCost(UUID loanLineId) {
            UnitCost cost = loanLineId == null ? null : loanCosts.get(loanLineId);
            return cost == null ? UnitCost.unknown("빌려 온 물건의 정산 전") : cost;
        }

        /** 장비 하나의 원가. */
        private UnitCost equipmentCost(UUID equipmentId) {
            EquipmentCost c = equipment.get(equipmentId);
            if (c == null) {
                return UnitCost.unknown("장비의 입고 단가를 모름(발주 없이 입고 등)");
            }
            if (c.basis() != null) {
                return c.priceKrw() == null
                        ? UnitCost.unknown("장비가 들어온 발주 품목·초기 재고의 단가 없음")
                        : UnitCost.known(c.priceKrw(), c.basis());
            }
            if (c.loanLineId() != null) {
                return loanCost(c.loanLineId());
            }
            return UnitCost.unknown("장비의 입고 단가를 모름(발주 없이 입고 등)");
        }

        private ProjectMarginView view(BigDecimal extraCost) {
            BigDecimal extra = extraCost.setScale(2, RoundingMode.HALF_UP);
            Map<UUID, Product> products = byProduct.isEmpty() ? Map.of() : queries.products(byProduct.keySet());
            List<UUID> order = byProduct.keySet().stream()
                    .sorted(Comparator.comparing((UUID id) -> products.get(id).itemCode())
                            .thenComparing(id -> id))
                    .toList();
            BigDecimal plannedSales = ZERO;
            BigDecimal plannedCost = ZERO;
            BigDecimal actualSales = ZERO;
            BigDecimal actualCost = ZERO;
            int plannedUnknown = 0;
            int actualUnknown = 0;
            List<ProductMargin> margins = new ArrayList<>();
            List<Warning> warnings = new ArrayList<>();
            for (UUID id : order) {
                Totals t = byProduct.get(id);
                Product product = products.get(id);
                int unknown = Math.max(t.actualUnknown, 0);
                plannedSales = plannedSales.add(t.salesAmount);
                plannedCost = plannedCost.add(t.purchaseAmount).add(t.allocatedAmount);
                actualSales = actualSales.add(t.deliveredAmount);
                actualCost = actualCost.add(t.actualAmount);
                plannedUnknown += t.purchaseUnknown + t.allocatedUnknown;
                actualUnknown += unknown;
                margins.add(new ProductMargin(
                        product,
                        new Sales(
                                t.salesQuantity,
                                t.salesAmount,
                                t.deliveredQuantity,
                                t.deliveredAmount,
                                List.copyOf(t.salesLines)),
                        new Purchase(t.purchaseQuantity, t.purchaseAmount, List.copyOf(t.purchaseLines)),
                        new AllocatedStock(t.allocatedQuantity, t.allocatedAmount, t.allocatedUnknown),
                        new ActualCost(t.deliveredQuantity, t.actualAmount, List.copyOf(t.bases), unknown),
                        t.salesAmount.subtract(t.purchaseAmount).subtract(t.allocatedAmount),
                        t.deliveredAmount.subtract(t.actualAmount)));
                t.unknownCauses.forEach((cause, count) -> {
                    if (count > 0) {
                        warnings.add(new Warning(COST_UNKNOWN, product, cause + " " + count + "개"));
                    }
                });
                priceWarnings.stream()
                        .filter(w -> w.productId().equals(id))
                        .forEach(w -> warnings.add(new Warning(PRICE_MISSING, product, w.detail())));
            }
            return new ProjectMarginView(
                    projectId,
                    summary(plannedSales, plannedCost.add(extra), extra, plannedUnknown),
                    summary(actualSales, actualCost.add(extra), extra, actualUnknown),
                    warnings,
                    margins);
        }
    }

    private static Summary summary(BigDecimal sales, BigDecimal cost, BigDecimal extra, int unknown) {
        BigDecimal margin = sales.subtract(cost);
        BigDecimal rate = sales.signum() == 0 ? null : margin.multiply(HUNDRED).divide(sales, 1, RoundingMode.HALF_UP);
        return new Summary(sales, cost, extra, margin, rate, unknown);
    }

    /** 단가 × 수량을 원 단위로 반올림한다. */
    private static BigDecimal won(BigDecimal price, int quantity) {
        return price.multiply(BigDecimal.valueOf(quantity))
                .setScale(0, RoundingMode.HALF_UP)
                .setScale(2);
    }

    private static String document(TradeLine line) {
        return (line.documentNo() == null ? "번호 없는 문서" : line.documentNo()) + " " + line.lineNo() + "번 품목";
    }

    /**
     * 한 개의 원가.
     *
     * @param price 모르면 null
     * @param cause 모를 때 경고에 쓸 까닭
     */
    private record UnitCost(BigDecimal price, List<String> bases, String cause) {

        static UnitCost known(BigDecimal price, String basis) {
            return new UnitCost(price, List.of(basis), null);
        }

        static UnitCost unknown(String cause) {
            return new UnitCost(null, List.of(), cause);
        }
    }

    private record PendingWarning(UUID productId, String detail) {}

    /** 제품 하나의 합계. */
    private static final class Totals {

        int salesQuantity;
        BigDecimal salesAmount = ZERO;
        int deliveredQuantity;
        BigDecimal deliveredAmount = ZERO;
        final List<SalesLine> salesLines = new ArrayList<>();
        int purchaseQuantity;
        BigDecimal purchaseAmount = ZERO;
        int purchaseUnknown;
        final List<PurchaseLine> purchaseLines = new ArrayList<>();
        int allocatedQuantity;
        BigDecimal allocatedAmount = ZERO;
        int allocatedUnknown;
        BigDecimal actualAmount = ZERO;
        int actualUnknown;
        final Set<String> bases = new TreeSet<>();
        final Map<String, Integer> unknownCauses = new LinkedHashMap<>();

        /** 나간 물건 quantity개(음수면 돌아온 것)의 원가를 더한다. */
        void actual(int quantity, UnitCost cost) {
            if (cost.price() == null) {
                actualUnknown += quantity;
                unknownCauses.merge(cost.cause(), quantity, Integer::sum);
            } else {
                actualAmount = actualAmount.add(won(cost.price(), quantity));
                if (quantity > 0) {
                    bases.addAll(cost.bases());
                }
            }
        }

        void add(UnitCost cost) {
            actual(1, cost);
        }

        void remove(UnitCost cost) {
            actual(-1, cost);
        }
    }
}
