package kr.co.unipoint.asset.inventory.application;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewDecided;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.SerialEquipments;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Known;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Place;
import kr.co.unipoint.asset.inventory.api.SerialEquipments.Stocked;
import kr.co.unipoint.asset.inventory.domain.StockCount;
import kr.co.unipoint.asset.inventory.domain.StockCountItems;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Count;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Line;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.NewLine;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Scope;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.Serial;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.SerialResult;
import kr.co.unipoint.asset.inventory.domain.StockCountRepository;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;
import kr.co.unipoint.asset.inventory.domain.StockKey;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.user.api.StockOperators;
import kr.co.unipoint.asset.warehouse.api.LocationLookup;
import kr.co.unipoint.asset.warehouse.api.LocationSnapshot;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 재고 실사 (재고 원장 처리 규칙 12절, 기능별 가이드 "재고 실사", INV-48·49). 준비 → 시작(범위 잠금, 장부 수량 저장) → 수량·시리얼 입력 → 제출. 차이가
 * 없으면 바로 끝나고(#85), 있으면 승인 요청({@code COUNT_DIFFERENCE})을 만든다. 승인하면 실사 조정을 기록하고({@link StockCountAdjustment}),
 * 반려하면 다시 센다(#61). 끝나기 전에는 취소할 수 있다.
 *
 * <p>실사 행을 잠그고(FOR UPDATE) 받은 version을 본 뒤 처리한다.
 */
@Service
public class StockCountService {

    private static final DateTimeFormatter NUMBER_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final StockLedger ledger;
    private final StockCountRepository counts;
    private final StockCountItems items;
    private final StockCountAdjustment adjustment;
    private final ProductLookup products;
    private final LocationLookup locations;
    private final SerialEquipments equipments;
    private final StockOperators operators;
    private final ReviewRequests reviews;
    private final StockCountQueries queries;

    StockCountService(
            StockLedger ledger,
            StockCountRepository counts,
            StockCountItems items,
            StockCountAdjustment adjustment,
            ProductLookup products,
            LocationLookup locations,
            SerialEquipments equipments,
            StockOperators operators,
            ReviewRequests reviews,
            StockCountQueries queries) {
        this.ledger = ledger;
        this.counts = counts;
        this.items = items;
        this.adjustment = adjustment;
        this.products = products;
        this.locations = locations;
        this.equipments = equipments;
        this.operators = operators;
        this.reviews = reviews;
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public Page<StockCountView> list(StockCountFilter filter, Pageable pageable) {
        return queries.find(filter, pageable);
    }

    /** 없으면 404. */
    @Transactional(readOnly = true)
    public StockCountView get(UUID id) {
        return queries.findOne(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))
                .withReviews(reviews.latestByTarget(ReviewRequests.TARGET_STOCK_COUNT, id));
    }

    /**
     * 준비. 검사 순서: 범위(창고와 위치·품목군과 제품을 함께 넣음 → 네 칸이 다 빔 → 없는 창고·위치·품목군·제품 → 자사 창고 위치가 아님) → 기준일(지난 날짜) → 담당자({@code STOCK_OPERATE}가 있는 사용 중인 계정) → 진행 중
     * 실사와 범위가 겹침(400 {@code STOCK_COUNT_LOCKED}).
     */
    @Transactional
    public UUID prepare(StockCountCommand.Prepare command, UUID actorId) {
        List<Scope> scopes = checkScopes(command.scopes());
        if (command.baseDate().isBefore(ledger.today())) {
            throw BusinessException.invalidField("baseDate", "PAST", "지난 날짜로는 실사를 준비할 수 없습니다");
        }
        if (!operators.isStockOperator(command.assigneeId())) {
            throw BusinessException.invalidField(
                    "assigneeId", "NOT_STOCK_OPERATOR", "재고 처리 권한(STOCK_OPERATE)이 있는 사용 중인 계정이 아닙니다");
        }
        checkNotCounting(scopes, null);
        String countNo = "SC-%s-%06d".formatted(command.baseDate().format(NUMBER_DATE), counts.nextNumber());
        StockCount count = counts.saveAndFlush(
                StockCount.prepare(countNo, command.baseDate(), command.assigneeId(), command.note(), actorId));
        items.saveScopes(count.id(), scopes);
        return count.id();
    }

    /**
     * 시작: 범위를 잠그고 범위 안 자사 창고 위치의 장부 수량(0보다 큰 것)과 시리얼 장비를 적는다. 준비 단계가 아니거나 기준일이 오늘이 아니면 400 {@code
     * STOCK_COUNT_STATE_INVALID}, 진행 중 실사와 범위가 겹치면 400 {@code STOCK_COUNT_LOCKED}.
     */
    @Transactional
    public void start(UUID id, int version, UUID actorId) {
        StockCount count = lock(id);
        count.checkVersion(version);
        count.start(ledger.today(), actorId);
        items.serializeStarts();
        checkNotCounting(items.scopes(id), id);
        Map<StockKey, Integer> book = items.lockBook(id);
        Map<StockKey, UUID> lineIds = items.insertLines(
                id,
                book.entrySet().stream()
                        .map(e -> new NewLine(e.getKey(), e.getValue()))
                        .toList());
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                book.keySet().stream().map(StockKey::productId).distinct().toList());
        List<Place> places = book.keySet().stream()
                .filter(key -> productById.get(key.productId()).serialManaged())
                .map(StockCountService::place)
                .toList();
        if (!places.isEmpty()) {
            List<Serial> serials = new ArrayList<>();
            for (Stocked s : equipments.stockedAt(places)) {
                serials.add(new Serial(
                        lineIds.get(key(s.place())), nullToBlank(s.serialNo()), s.equipmentId(), SerialResult.MISSING));
            }
            items.replaceSerials(id, lineIds.values(), serials);
        }
        counts.saveAndFlush(count);
    }

    /**
     * 수량 입력(진행 중에만, 같은 품목을 다시 보내면 덮어쓴다). 검사 순서: 품목(없는 품목 id, 같은 품목 두 번 → 새 품목은 제품·위치·소유 규칙·범위 안 자사
     * 창고 위치·이미 있는 품목) → 시리얼 수(시리얼 제품은 수량만큼, 아니면 없음) → 같은 실사 안 같은 시리얼(400 {@code SERIAL_DUPLICATE}) → 실물에만
     * 있는 시리얼이 이미 있는 장비면 받을 수 있는지({@link #checkKnownSerials}). 시리얼 제품은 입력한 시리얼을 지금 그 자리의 장비와 대조해 다시 적는다(재고
     * 원장 처리 규칙 12.2).
     */
    @Transactional
    public void enter(UUID id, int version, List<StockCountCommand.Line> inputs, UUID actorId) {
        StockCount count = lock(id);
        count.checkVersion(version);
        count.counted(actorId);
        List<Line> lines = items.lines(id);
        Map<UUID, Line> lineById = new HashMap<>();
        Set<StockKey> existingKeys = new HashSet<>();
        for (Line line : lines) {
            lineById.put(line.id(), line);
            existingKeys.add(line.key());
        }
        List<StockKey> keys = resolveKeys(id, inputs, lineById, existingKeys);
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                keys.stream().map(StockKey::productId).distinct().toList());
        for (int i = 0; i < inputs.size(); i++) {
            StockKey key = keys.get(i);
            ProductSnapshot product = productById.get(key.productId());
            if (product == null) {
                throw BusinessException.invalidField("lines[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            checkSerialCount(product, inputs.get(i), i);
        }
        Set<UUID> requestedLines = new HashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            if (inputs.get(i).lineId() != null) {
                requestedLines.add(inputs.get(i).lineId());
            }
        }
        checkSerialDuplicates(id, inputs, keys, requestedLines);

        List<NewLine> newLines = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            if (inputs.get(i).lineId() == null) {
                newLines.add(new NewLine(keys.get(i), 0));
            }
        }
        Map<StockKey, UUID> created = items.insertLines(id, newLines);
        List<UUID> ids = new ArrayList<>();
        List<Count> entered = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            StockCountCommand.Line input = inputs.get(i);
            UUID lineId = input.lineId() != null ? input.lineId() : created.get(keys.get(i));
            ids.add(lineId);
            entered.add(new Count(lineId, input.countedQuantity(), input.recounted(), blankToNull(input.note())));
        }
        items.updateCounts(entered);

        List<Integer> serialInputs = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            if (productById.get(keys.get(i).productId()).serialManaged()) {
                serialInputs.add(i);
            }
        }
        if (!serialInputs.isEmpty()) {
            Map<Place, List<Stocked>> bookByPlace = new HashMap<>();
            for (Stocked s : equipments.stockedAt(
                    serialInputs.stream().map(i -> place(keys.get(i))).toList())) {
                bookByPlace.computeIfAbsent(s.place(), p -> new ArrayList<>()).add(s);
            }
            List<Serial> serials = new ArrayList<>();
            List<UUID> serialLineIds = new ArrayList<>();
            Map<Integer, List<String>> unexpected = new LinkedHashMap<>();
            for (int i : serialInputs) {
                serialLineIds.add(ids.get(i));
                List<Serial> matched = match(
                        ids.get(i),
                        bookByPlace.getOrDefault(place(keys.get(i)), List.of()),
                        inputs.get(i).serials());
                serials.addAll(matched);
                unexpected.put(
                        i,
                        matched.stream()
                                .filter(s -> s.result() == SerialResult.UNEXPECTED
                                        && !s.serialNo().isEmpty())
                                .map(Serial::serialNo)
                                .toList());
            }
            checkKnownSerials(id, keys, unexpected);
            items.replaceSerials(id, serialLineIds, serials);
        }
        counts.saveAndFlush(count);
    }

    /**
     * 실물에만 있는 시리얼이 이미 있는 장비인지 보고 받을 수 있는지 정한다(재고 원장 처리 규칙 12.2·12.3). 처음 보는 시리얼은 승인하면 새 장비가 된다. 분실
     * 장비(승인하면 되돌림)와 이 실사 범위 안에 다른 자리로 적힌 장비(그 자리에서 장부에만 있음이 되어 승인하면 이 자리로 옮겨짐)는 소유가 같아야 한다. 소유(자사·타사와
     * 그 업체)는 실물을 보고 알 수 없는 계약 사실이라 실사로 바꾸지 않는다({@code OWNER_MISMATCH}). 범위 밖 자리에 있는 장비({@code OUT_OF_SCOPE})와 납품·대여
     * 등으로 재고에 없는 장비({@code NOT_IN_STOCK})는 받지 않는다. 승인하면 같은 시리얼로 새 장비를 만들 수 없어 막히므로 입력할 때 알린다.
     *
     * @param unexpected 입력 줄 번호 → 실물에만 있는 시리얼(빈 값 제외)
     */
    private void checkKnownSerials(UUID countId, List<StockKey> keys, Map<Integer, List<String>> unexpected) {
        Map<UUID, Set<String>> serialsByProduct = new LinkedHashMap<>();
        unexpected.forEach((i, serials) -> serialsByProduct
                .computeIfAbsent(keys.get(i).productId(), p -> new LinkedHashSet<>())
                .addAll(serials));
        Map<UUID, Map<String, Known>> known = new HashMap<>();
        serialsByProduct.forEach((productId, serials) -> {
            if (!serials.isEmpty()) {
                known.put(productId, equipments.bySerial(productId, serials));
            }
        });
        List<StockKey> elsewhere = known.values().stream()
                .flatMap(m -> m.values().stream())
                .filter(k -> k.place() != null)
                .map(k -> key(k.place()))
                .distinct()
                .toList();
        Set<StockKey> inScope = items.covered(countId, elsewhere);
        unexpected.forEach((i, serials) -> {
            StockKey key = keys.get(i);
            for (String serialNo : serials) {
                Known k = known.getOrDefault(key.productId(), Map.of()).get(serialNo);
                if (k == null) {
                    continue;
                }
                String field = "lines[" + i + "].serials";
                if (!k.lost() && k.place() == null) {
                    throw BusinessException.invalidField(
                            field, "NOT_IN_STOCK", "시리얼 " + serialNo + "은 재고에 없는 장비입니다(납품·대여 등)");
                }
                if (!k.lost() && !inScope.contains(key(k.place()))) {
                    throw BusinessException.invalidField(
                            field, "OUT_OF_SCOPE", "시리얼 " + serialNo + "은 이 실사 범위 밖 자리에 있는 장비입니다");
                }
                if (k.ownerType() != key.ownerType() || !Objects.equals(k.ownerPartnerId(), key.ownerPartnerId())) {
                    throw BusinessException.invalidField(
                            field, "OWNER_MISMATCH", "시리얼 " + serialNo + "은 소유가 다른 장비입니다. 그 소유의 품목에 넣어 주세요");
                }
            }
        });
    }

    /** @param reviewRequestId 차이가 있어 만든 승인 요청. 차이가 없어 바로 끝났으면 null */
    public record Submitted(UUID reviewRequestId) {}

    /**
     * 제출(진행 중에만). 세지 않은 품목이 있으면 400 {@code STOCK_COUNT_STATE_INVALID}({@code details.uncountedLineIds}). 차이가 없으면 바로
     * 끝낸다(#85). 차이가 있으면 승인자를 확인하고(비었거나 {@code APPROVE} 권한자가 아니면 400) 승인 대기로 바꾸고 승인 요청을 만든다. 반려 알림은 요청자와
     * 실사 담당자가 받는다(#61).
     */
    @Transactional
    public Submitted submit(UUID id, int version, UUID reviewerId, UUID actorId) {
        StockCount count = lock(id);
        count.checkVersion(version);
        count.checkStatus(Set.of(StockCountStatus.IN_PROGRESS));
        List<Line> lines = items.lines(id);
        List<UUID> uncounted = lines.stream()
                .filter(line -> line.countedQuantity() == null)
                .map(Line::id)
                .toList();
        if (!uncounted.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.STOCK_COUNT_STATE_INVALID,
                    "세지 않은 품목이 있습니다",
                    null,
                    Map.of("status", count.status().name(), "uncountedLineIds", uncounted));
        }
        long differentLines = lines.stream()
                .filter(line -> line.countedQuantity() != line.bookQuantity())
                .count();
        long serialDifferences = items.serials(id).stream()
                .filter(s -> s.result() != SerialResult.MATCHED)
                .count();
        if (differentLines == 0 && serialDifferences == 0) {
            count.closeWithoutDifference(actorId);
            counts.saveAndFlush(count);
            return new Submitted(null);
        }
        reviews.checkReviewer(reviewerId);
        count.submitForReview(actorId);
        counts.saveAndFlush(count);
        String summary = "실사 차이 · " + count.countNo() + " · 수량 차이 " + differentLines + "줄"
                + (serialDifferences == 0 ? "" : " · 시리얼 차이 " + serialDifferences + "건");
        UUID requestId = reviews.requestApproval(
                ReviewRequests.COUNT_DIFFERENCE,
                ReviewRequests.TARGET_STOCK_COUNT,
                id,
                summary,
                reviewerId,
                count.assigneeId(),
                actorId);
        return new Submitted(requestId);
    }

    /** 취소(끝나기 전에만). 승인 대기였으면 승인 요청을 닫는다. 끝난 실사는 400 {@code STOCK_COUNT_STATE_INVALID}. */
    @Transactional
    public void cancel(UUID id, int version, String reason, UUID actorId) {
        StockCount count = lock(id);
        count.checkVersion(version);
        boolean inReview = count.status() == StockCountStatus.REVIEW;
        count.cancel(reason, actorId);
        counts.saveAndFlush(count);
        if (inReview) {
            reviews.withdraw(
                    ReviewRequests.COUNT_DIFFERENCE,
                    ReviewRequests.TARGET_STOCK_COUNT,
                    id,
                    "실사 취소: " + reason.strip(),
                    actorId);
        }
    }

    /**
     * 실사 차이 승인·반려(대기함에서, 같은 트랜잭션). 승인하면 실사 조정을 기록하고, 반려하면 입력한 수량은 그대로 두고 진행 중으로 돌린다(#61). 조정이 막히면(마감된
     * 달, 지난 날짜 음수 등) 승인도 저장되지 않는다.
     */
    @EventListener
    public void onReviewDecided(ReviewDecided decided) {
        if (!ReviewRequests.COUNT_DIFFERENCE.equals(decided.requestType())) {
            return;
        }
        StockCount count = lock(decided.targetId());
        if (decided.approved()) {
            adjustment.apply(count, decided.actorId());
        } else {
            count.reject(decided.actorId());
            counts.saveAndFlush(count);
        }
    }

    private StockCount lock(UUID id) {
        return counts.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 범위 칸을 본다. 창고·품목군은 고른 그대로 두고 잠금·시작 때 위치의 창고·제품의 품목군으로 맞춘다(재고 원장 처리 규칙 12.1 ①). 창고·위치·품목군·제품
     * 행은 공유 잠금해 실사를 준비하는 동안 지워지지 않게 한다. 같은 줄은 하나로 둔다.
     */
    private List<Scope> checkScopes(List<StockCountCommand.Scope> requested) {
        for (int i = 0; i < requested.size(); i++) {
            StockCountCommand.Scope s = requested.get(i);
            String at = "scopes[" + i + "]";
            if (s.warehouseId() != null && s.locationId() != null) {
                throw BusinessException.invalidField(at + ".locationId", "INVALID", "창고와 위치 중 하나만 고릅니다");
            }
            if (s.categoryId() != null && s.productId() != null) {
                throw BusinessException.invalidField(at + ".productId", "INVALID", "품목군과 제품 중 하나만 고릅니다");
            }
            if (s.warehouseId() == null && s.locationId() == null && s.categoryId() == null && s.productId() == null) {
                throw BusinessException.invalidField(at, "REQUIRED", "창고·위치·품목군·제품 중 하나는 골라야 합니다");
            }
        }
        Set<UUID> warehouses = locations.lockWarehouses(ids(requested, StockCountCommand.Scope::warehouseId));
        Map<UUID, LocationSnapshot> locationById =
                locations.lockForStock(ids(requested, StockCountCommand.Scope::locationId));
        Set<UUID> categories = products.lockCategories(ids(requested, StockCountCommand.Scope::categoryId));
        Map<UUID, ProductSnapshot> productById =
                products.lockForStock(ids(requested, StockCountCommand.Scope::productId));
        Set<Scope> scopes = new LinkedHashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            StockCountCommand.Scope s = requested.get(i);
            String at = "scopes[" + i + "].";
            if (s.warehouseId() != null && !warehouses.contains(s.warehouseId())) {
                throw BusinessException.invalidField(at + "warehouseId", "NOT_FOUND", "없는 창고입니다");
            }
            if (s.locationId() != null) {
                LocationSnapshot location = locationById.get(s.locationId());
                if (location == null) {
                    throw BusinessException.invalidField(at + "locationId", "NOT_FOUND", "없는 위치입니다");
                }
                if (!location.internal()) {
                    throw BusinessException.invalidField(at + "locationId", "NOT_INTERNAL", "자사 창고 위치만 실사합니다");
                }
            }
            if (s.categoryId() != null && !categories.contains(s.categoryId())) {
                throw BusinessException.invalidField(at + "categoryId", "NOT_FOUND", "없는 품목군입니다");
            }
            if (s.productId() != null && !productById.containsKey(s.productId())) {
                throw BusinessException.invalidField(at + "productId", "NOT_FOUND", "없는 제품입니다");
            }
            scopes.add(new Scope(s.warehouseId(), s.locationId(), s.categoryId(), s.productId()));
        }
        return List.copyOf(scopes);
    }

    private static List<UUID> ids(
            List<StockCountCommand.Scope> scopes, java.util.function.Function<StockCountCommand.Scope, UUID> field) {
        return scopes.stream().map(field).filter(Objects::nonNull).distinct().toList();
    }

    private void checkNotCounting(List<Scope> scopes, UUID exceptCountId) {
        List<String> counting = items.overlappingCounts(scopes, exceptCountId);
        if (!counting.isEmpty()) {
            throw new BusinessException(ErrorCode.STOCK_COUNT_LOCKED, null, "INV-48", Map.of("countNos", counting));
        }
    }

    /** 입력 줄마다 재고 키. 새 품목은 범위 안 자사 창고 위치이고 아직 없는 키여야 한다. */
    private List<StockKey> resolveKeys(
            UUID countId, List<StockCountCommand.Line> inputs, Map<UUID, Line> lineById, Set<StockKey> existing) {
        Map<UUID, LocationSnapshot> locationById = locations.lockForStock(inputs.stream()
                .filter(input -> input.lineId() == null && input.locationId() != null)
                .map(StockCountCommand.Line::locationId)
                .distinct()
                .toList());
        List<StockKey> keys = new ArrayList<>();
        Map<Integer, StockKey> newKeys = new LinkedHashMap<>();
        Set<StockKey> seen = new HashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            StockCountCommand.Line input = inputs.get(i);
            String field = "lines[" + i + "]";
            StockKey key;
            if (input.lineId() != null) {
                Line line = lineById.get(input.lineId());
                if (line == null) {
                    throw BusinessException.invalidField(field + ".lineId", "NOT_FOUND", "이 실사의 품목이 아닙니다");
                }
                key = line.key();
            } else {
                if (input.productId() == null
                        || input.locationId() == null
                        || input.stockCondition() == null
                        || input.ownerType() == null) {
                    throw BusinessException.invalidField(field, "REQUIRED", "품목 id 또는 제품·위치·상태·소유 구분이 필요합니다");
                }
                key = StockKey.of(
                        input.productId(),
                        input.locationId(),
                        input.stockCondition(),
                        input.ownerType(),
                        input.ownerPartnerId(),
                        field + ".ownerPartnerId");
                LocationSnapshot location = locationById.get(key.locationId());
                if (location == null) {
                    throw BusinessException.invalidField(field + ".locationId", "NOT_FOUND", "없는 위치입니다");
                }
                if (!location.internal()) {
                    throw BusinessException.invalidField(
                            field + ".locationId", "OUT_OF_SCOPE", "실사 범위 안 자사 창고 위치가 아닙니다");
                }
                newKeys.put(i, key);
                if (existing.contains(key)) {
                    throw BusinessException.invalidField(field, "LINE_EXISTS", "이미 있는 품목입니다. 품목 id로 입력해 주세요");
                }
            }
            if (!seen.add(key)) {
                throw BusinessException.invalidField(field, "DUPLICATE", "같은 품목을 두 번 입력했습니다");
            }
            keys.add(key);
        }
        Set<StockKey> covered = items.covered(countId, newKeys.values());
        newKeys.forEach((i, key) -> {
            if (!covered.contains(key)) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].locationId", "OUT_OF_SCOPE", "실사 범위 안 자사 창고 위치가 아닙니다");
            }
        });
        return keys;
    }

    /** 시리얼 제품은 실물 수량만큼 시리얼을 넣는다(INV-23). 시리얼 제품이 아니면 넣지 않는다. */
    private static void checkSerialCount(ProductSnapshot product, StockCountCommand.Line input, int index) {
        if (product.serialManaged()) {
            if (input.serials().size() != input.countedQuantity()) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("line", index);
                details.put("quantity", input.countedQuantity());
                details.put("serialCount", input.serials().size());
                throw new BusinessException(ErrorCode.SERIAL_COUNT_MISMATCH, null, "INV-23", details);
            }
        } else if (!input.serials().isEmpty()) {
            throw BusinessException.invalidField(
                    "lines[" + index + "].serials", "NOT_SERIAL_MANAGED", "시리얼 관리 제품이 아닙니다");
        }
    }

    /** 한 실사 안에서 같은 제품의 같은 시리얼은 한 번만 센다(빈 값 제외). 이번에 다시 적는 품목의 기존 입력은 빼고 본다. */
    private void checkSerialDuplicates(
            UUID countId, List<StockCountCommand.Line> inputs, List<StockKey> keys, Set<UUID> requestedLines) {
        Map<UUID, UUID> productByLine = new HashMap<>();
        for (Line line : items.lines(countId)) {
            productByLine.put(line.id(), line.key().productId());
        }
        Set<String> seen = new HashSet<>();
        for (Serial s : items.serials(countId)) {
            if (s.result() != SerialResult.MISSING && !s.serialNo().isEmpty() && !requestedLines.contains(s.lineId())) {
                seen.add(productByLine.get(s.lineId()) + "|" + s.serialNo());
            }
        }
        Set<String> duplicates = new LinkedHashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            for (String serialNo : inputs.get(i).serials()) {
                if (!serialNo.isEmpty() && !seen.add(keys.get(i).productId() + "|" + serialNo)) {
                    duplicates.add(serialNo);
                }
            }
        }
        if (!duplicates.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.SERIAL_DUPLICATE,
                    "같은 실사에 같은 시리얼을 두 번 입력했습니다",
                    "INV-17",
                    Map.of("serialNos", List.copyOf(duplicates)));
        }
    }

    /**
     * 장부 장비와 입력 시리얼을 대조한다(재고 원장 처리 규칙 12.2). 시리얼이 같으면 맞음, 장부에만 있으면 없음, 입력에만 있으면 실물에만 있음. 미확인 장비와 빈 값
     * 입력은 수로 맞춘다: 적은 쪽만큼 맞음, 남은 장부 미확인 장비는 없음, 남은 빈 값은 실물에만 있음.
     */
    private static List<Serial> match(UUID lineId, List<Stocked> book, List<String> entered) {
        List<Serial> result = new ArrayList<>();
        Map<String, Stocked> bookBySerial = new LinkedHashMap<>();
        List<Stocked> unknown = new ArrayList<>();
        for (Stocked s : book) {
            if (s.serialNo() == null) {
                unknown.add(s);
            } else {
                bookBySerial.put(s.serialNo(), s);
            }
        }
        int blanks = 0;
        for (String serialNo : entered) {
            if (serialNo.isEmpty()) {
                blanks++;
                continue;
            }
            Stocked matched = bookBySerial.remove(serialNo);
            result.add(
                    matched == null
                            ? new Serial(lineId, serialNo, null, SerialResult.UNEXPECTED)
                            : new Serial(lineId, serialNo, matched.equipmentId(), SerialResult.MATCHED));
        }
        for (Stocked s : bookBySerial.values()) {
            result.add(new Serial(lineId, s.serialNo(), s.equipmentId(), SerialResult.MISSING));
        }
        for (int i = 0; i < unknown.size(); i++) {
            result.add(new Serial(
                    lineId,
                    "",
                    unknown.get(i).equipmentId(),
                    i < blanks ? SerialResult.MATCHED : SerialResult.MISSING));
        }
        for (int i = unknown.size(); i < blanks; i++) {
            result.add(new Serial(lineId, "", null, SerialResult.UNEXPECTED));
        }
        return result;
    }

    static Place place(StockKey key) {
        return new Place(key.productId(), key.locationId(), key.condition(), key.ownerType(), key.ownerPartnerId());
    }

    private static StockKey key(Place place) {
        return new StockKey(
                place.productId(),
                place.locationId(),
                place.stockCondition(),
                place.ownerType(),
                place.ownerPartnerId());
    }

    private static String nullToBlank(String value) {
        return value == null ? "" : value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
