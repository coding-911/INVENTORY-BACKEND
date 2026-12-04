package kr.co.unipoint.asset.equipment.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewRequests;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.equipment.domain.Equipment;
import kr.co.unipoint.asset.equipment.domain.EquipmentEvent;
import kr.co.unipoint.asset.equipment.domain.EquipmentEventRepository;
import kr.co.unipoint.asset.equipment.domain.EquipmentRepository;
import kr.co.unipoint.asset.equipment.domain.ProductSerial;
import kr.co.unipoint.asset.equipment.domain.SerialStatus;
import kr.co.unipoint.asset.inventory.api.PeriodClosings;
import kr.co.unipoint.asset.partner.api.PartnerLookup;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import kr.co.unipoint.asset.project.api.ProjectLookup.DocumentRef;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 장비 목록·상세, 시리얼·메모 수정, 기준일 이전 납품 장비 등록 (API 목록 "장비 목록 (시리얼 찾기)", "장비 상세 (이력 포함)", "장비 시리얼·메모 수정", "기준일
 * 이전 납품 장비 등록").
 */
@Service
public class EquipmentService {

    static final String SERIAL_CORRECTED = "SERIAL_CORRECTED";
    static final String SERIAL_CONFIRMED = "SERIAL_CONFIRMED";
    static final String NOTE_CHANGED = "NOTE_CHANGED";

    private static final String SALES = "SALES";

    private final Clock clock;
    private final EquipmentQueries queries;
    private final EquipmentRepository equipment;
    private final EquipmentEventRepository events;
    private final SerialDuplicates serials;
    private final ReviewRequests reviews;
    private final PeriodClosings periods;
    private final ProductLookup products;
    private final PartnerLookup partners;
    private final ProjectLookup projects;

    EquipmentService(
            Clock clock,
            EquipmentQueries queries,
            EquipmentRepository equipment,
            EquipmentEventRepository events,
            SerialDuplicates serials,
            ReviewRequests reviews,
            PeriodClosings periods,
            ProductLookup products,
            PartnerLookup partners,
            ProjectLookup projects) {
        this.clock = clock;
        this.queries = queries;
        this.equipment = equipment;
        this.events = events;
        this.serials = serials;
        this.reviews = reviews;
        this.periods = periods;
        this.products = products;
        this.partners = partners;
        this.projects = projects;
    }

    @Transactional(readOnly = true)
    public Page<EquipmentView> list(EquipmentFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }

    /** 이력을 날짜순으로 붙인다. 없으면 404. */
    @Transactional(readOnly = true)
    public EquipmentView get(UUID id) {
        EquipmentView view = queries.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return view.withEvents(queries.findEvents(id));
    }

    /** 주어진 순서대로, 이력 없이. */
    @Transactional(readOnly = true)
    public List<EquipmentView> getAll(List<UUID> ids) {
        return queries.findAll(ids);
    }

    /**
     * 시리얼·메모를 고친다. 상태·위치는 처리로만 바뀐다. 재고 수량은 바뀌지 않는다. 이력 날짜는 오늘이다.
     *
     * <p>미확인 시리얼을 채우면 확인된 시리얼이 된다(이력 {@code SERIAL_CONFIRMED}). 확인된 시리얼을 바꾸면 사유와 승인자가 필요하고(이력 {@code SERIAL_CORRECTED}),
     * 고객에게 납품한 적이 있는 장비면 {@code RECORD_CORRECT}가 없을 때 403이다(INV-61). 확인된 시리얼을 바꾸면 누가 고치든 사후 확인 요청({@code
     * SERIAL_CHANGE})을 만든다. 확인 전인 요청이 있으면 새로 만들지 않는다(#87, INV-77). 메모를 바꾸면 이력 {@code NOTE_CHANGED}.
     *
     * <p>검사 순서: 장비(없음 404) → version(409) → 시리얼 비우기 400 → 사유 400 → 승인자 400 → 권한 403 → 시리얼 겹침({@code SERIAL_DUPLICATE}).
     *
     * @param canCorrectRecords {@code RECORD_CORRECT}가 있으면 납품한 적 있는 장비의 시리얼도 고친다
     */
    @Transactional
    public EquipmentView update(UUID id, EquipmentUpdate update, boolean canCorrectRecords, UUID actorId) {
        Equipment target = equipment.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        target.checkVersion(update.version());
        LocalDate today = LocalDate.now(clock);
        List<EquipmentEvent> saved = new ArrayList<>();
        if (update.serialNo() != null) {
            changeSerial(target, update, canCorrectRecords, today, saved, actorId);
        }
        if (update.note() != null && !Objects.equals(blankToNull(update.note()), target.note())) {
            String old = target.note();
            target.changeNote(blankToNull(update.note()), actorId);
            saved.add(EquipmentEvent.valueChanged(target.id(), NOTE_CHANGED, today, old, target.note(), null, actorId));
        }
        if (!saved.isEmpty()) {
            serials.save(() -> equipment.saveAllAndFlush(List.of(target)));
            events.saveAllAndFlush(saved);
        }
        return get(id);
    }

    private void changeSerial(
            Equipment target,
            EquipmentUpdate update,
            boolean canCorrectRecords,
            LocalDate today,
            List<EquipmentEvent> saved,
            UUID actorId) {
        String value = update.serialNo().strip();
        if (value.isEmpty()) {
            throw BusinessException.invalidField("serialNo", "REQUIRED", "시리얼을 비울 수 없습니다");
        }
        String old = target.serialNo();
        if (value.equals(old)) {
            return;
        }
        boolean confirmed = target.serialStatus() == SerialStatus.CONFIRMED;
        String reason = blankToNull(update.reason());
        if (confirmed) {
            if (reason == null) {
                throw BusinessException.invalidField("reason", "REQUIRED", "시리얼을 바꾸는 사유를 넣어 주세요");
            }
            reviews.checkReviewer(update.reviewerId());
            if (!canCorrectRecords && events.everDelivered(target.id())) {
                throw new BusinessException(
                        ErrorCode.FORBIDDEN,
                        "고객에게 납품한 적이 있는 장비의 시리얼은 기록 정정 권한(RECORD_CORRECT)이 있어야 고칠 수 있습니다",
                        "INV-61",
                        null);
            }
        }
        serials.check(List.of(new ProductSerial(target.productId(), value)));
        target.changeSerial(value, actorId);
        saved.add(EquipmentEvent.valueChanged(
                target.id(), confirmed ? SERIAL_CORRECTED : SERIAL_CONFIRMED, today, old, value, reason, actorId));
        if (confirmed) {
            reviews.requestCheck(
                    ReviewRequests.SERIAL_CHANGE,
                    ReviewRequests.TARGET_EQUIPMENT,
                    target.id(),
                    "시리얼 " + old + " → " + value,
                    update.reviewerId(),
                    actorId);
        }
    }

    /**
     * 기준일 이전에 고객에게 납품한 장비를 원장 없이 납품 완료 상태로 넣는다(확정 사항 #50, INV-58). 매출 문서를 연결하면 장비 이력의 출처로 남긴다. 사용 중지된
     * 제품·거래처도 지난 납품이므로 넣을 수 있다. 보증은 4단계 이후에 더한다.
     *
     * <p>검사 순서: 기준일(정하지 않음·기준일 이후 납품일 400) → 제품(없음·시리얼 관리 아님 400) → 거래처·프로젝트(없음 400) → 매출 문서(없음·그 프로젝트의 매출
     * 문서 아님 400) → 시리얼 겹침({@code SERIAL_DUPLICATE}).
     *
     * @return 만든 장비 id. 요청 순서와 같다
     */
    @Transactional
    public List<UUID> registerPreCutover(List<PreCutoverItem> items, UUID actorId) {
        LocalDate cutover = periods.lockCutoverDate()
                .orElseThrow(() -> BusinessException.invalidField("items", "CUTOVER_NOT_SET", "기준일을 먼저 정해 주세요"));
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i).deliveredDate().isBefore(cutover)) {
                throw BusinessException.invalidField(
                        "items[" + i + "].deliveredDate", "NOT_BEFORE_CUTOVER", "납품일은 기준일(" + cutover + ")보다 앞서야 합니다");
            }
        }
        Map<UUID, ProductSnapshot> productById = products.lockForStock(
                items.stream().map(PreCutoverItem::productId).distinct().toList());
        for (int i = 0; i < items.size(); i++) {
            PreCutoverItem item = items.get(i);
            ProductSnapshot product = productById.get(item.productId());
            if (product == null) {
                throw BusinessException.invalidField("items[" + i + "].productId", "NOT_FOUND", "없는 제품입니다");
            }
            if (!product.serialManaged()) {
                throw BusinessException.invalidField(
                        "items[" + i + "].productId", "NOT_SERIAL_MANAGED", "시리얼 관리 제품만 장비로 넣습니다");
            }
            if (partners.lockActive(item.deliveredPartnerId()).isEmpty()) {
                throw BusinessException.invalidField("items[" + i + "].deliveredPartnerId", "NOT_FOUND", "없는 거래처입니다");
            }
            if (!projects.lockExists(item.projectId())) {
                throw BusinessException.invalidField("items[" + i + "].projectId", "NOT_FOUND", "없는 프로젝트입니다");
            }
            if (item.salesDocumentId() != null) {
                checkSalesDocument(item, i);
            }
        }
        serials.check(items.stream()
                .map(item -> new ProductSerial(item.productId(), blankToNull(item.serialNo())))
                .toList());
        List<Equipment> created = items.stream()
                .map(item -> Equipment.preCutoverDelivery(
                        item.productId(),
                        blankToNull(item.serialNo()),
                        item.deliveredPartnerId(),
                        item.projectId(),
                        item.deliveredDate(),
                        item.note(),
                        actorId))
                .toList();
        List<Equipment> saved = serials.save(() -> equipment.saveAllAndFlush(created));
        List<EquipmentEvent> history = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            PreCutoverItem item = items.get(i);
            history.add(EquipmentEvent.preCutoverDelivery(
                    saved.get(i).id(),
                    item.deliveredDate(),
                    item.salesDocumentId(),
                    blankToNull(item.note()),
                    actorId));
        }
        events.saveAllAndFlush(history);
        return saved.stream().map(Equipment::id).toList();
    }

    private void checkSalesDocument(PreCutoverItem item, int index) {
        String field = "items[" + index + "].salesDocumentId";
        DocumentRef document = projects.findDocument(item.salesDocumentId())
                .orElseThrow(() -> BusinessException.invalidField(field, "NOT_FOUND", "없는 문서입니다"));
        if (!SALES.equals(document.tradeType()) || !document.projectId().equals(item.projectId())) {
            throw BusinessException.invalidField(field, "NOT_PROJECT_SALES", "이 프로젝트의 매출 문서가 아닙니다");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
