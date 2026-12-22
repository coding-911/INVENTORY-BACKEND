package kr.co.unipoint.asset.inventory.application;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kr.co.unipoint.asset.admin.api.ReviewSummary;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.inventory.application.Refs.CategoryRef;
import kr.co.unipoint.asset.inventory.application.Refs.LocationRef;
import kr.co.unipoint.asset.inventory.application.Refs.PartnerRef;
import kr.co.unipoint.asset.inventory.application.Refs.ProductRef;
import kr.co.unipoint.asset.inventory.application.Refs.UserRef;
import kr.co.unipoint.asset.inventory.application.Refs.WarehouseRef;
import kr.co.unipoint.asset.inventory.domain.StockCountItems.SerialResult;
import kr.co.unipoint.asset.inventory.domain.StockCountStatus;

/**
 * 실사 (응답 객체 {@code StockCount}, API 명세서 3절).
 *
 * @param approvedBy 차이를 승인한 사람. 차이 없이 끝났으면 null
 * @param adjustmentTransactionId 차이를 반영한 실사 조정 처리
 * @param lines 상세 조회에서만. 목록에서는 null
 * @param reviews 차이 승인 요청(종류마다 가장 최근 것). 상세 조회에서만. 목록에서는 null
 * @param bookHidden 장부 수량·차이·시리얼 대조를 숨겼는지(OP2, {@link #forViewer})
 */
public record StockCountView(
        UUID id,
        String countNo,
        List<ScopeView> scopes,
        LocalDate baseDate,
        UserRef assignee,
        StockCountStatus status,
        OffsetDateTime startedAt,
        UserRef approvedBy,
        OffsetDateTime approvedAt,
        UUID adjustmentTransactionId,
        String note,
        UserRef createdBy,
        OffsetDateTime createdAt,
        List<LineView> lines,
        List<ReviewSummary> reviews,
        boolean bookHidden,
        int version) {

    /** 범위와 품목을 붙인다. */
    public StockCountView withItems(List<ScopeView> scopeViews, List<LineView> lineViews) {
        return new StockCountView(
                id,
                countNo,
                scopeViews,
                baseDate,
                assignee,
                status,
                startedAt,
                approvedBy,
                approvedAt,
                adjustmentTransactionId,
                note,
                createdBy,
                createdAt,
                lineViews,
                reviews,
                bookHidden,
                version);
    }

    /** 승인 요청 결과를 붙인다. */
    public StockCountView withReviews(List<ReviewSummary> value) {
        return new StockCountView(
                id,
                countNo,
                scopes,
                baseDate,
                assignee,
                status,
                startedAt,
                approvedBy,
                approvedAt,
                adjustmentTransactionId,
                note,
                createdBy,
                createdAt,
                lines,
                List.copyOf(value),
                bookHidden,
                version);
    }

    /**
     * 세는 동안(준비·진행 중) 실사 담당자와 승인 권한({@code APPROVE})이 없는 사람에게는 장부 수량·차이·시리얼 대조를 숨긴다(OP2, 장부를 보고 맞춰 세지
     * 않게). 시리얼은 넣은 것만 대조 결과 없이 보인다. 제출한 뒤에는 모두 보인다.
     */
    public StockCountView forViewer(UUID viewerId, boolean canApprove) {
        boolean counting = status == StockCountStatus.PREPARED || status == StockCountStatus.IN_PROGRESS;
        boolean assigned = assignee != null && assignee.id().equals(viewerId);
        if (!counting || (canApprove && !assigned)) {
            return this;
        }
        return new StockCountView(
                id,
                countNo,
                scopes,
                baseDate,
                assignee,
                status,
                startedAt,
                approvedBy,
                approvedAt,
                adjustmentTransactionId,
                note,
                createdBy,
                createdAt,
                lines == null ? null : lines.stream().map(LineView::withoutBook).toList(),
                reviews,
                true,
                version);
    }

    /**
     * 범위 한 줄: (창고·위치·전체) × (품목군·제품·전체). 창고·품목군은 그 안의 모든 위치·제품이고 실사 중에 생긴 것도 든다(재고 원장 처리 규칙 12.1 ①). 창고와
     * 위치, 품목군과 제품은 하나만 있다.
     */
    public record ScopeView(WarehouseRef warehouse, LocationRef location, CategoryRef category, ProductRef product) {}

    /**
     * 품목.
     *
     * @param serialManaged 시리얼 관리 제품이면 수량만큼 시리얼을 입력한다
     * @param bookQuantity 장부 수량. 숨겼으면 null
     * @param countedQuantity 아직 안 셌으면 null
     * @param difference 실물 − 장부. 안 셌거나 숨겼으면 null
     * @param serials 시리얼 제품의 대조 결과. 아니면 빈 목록
     */
    public record LineView(
            UUID id,
            ProductRef product,
            boolean serialManaged,
            LocationRef location,
            StockCondition stockCondition,
            OwnerType ownerType,
            PartnerRef ownerPartner,
            Integer bookQuantity,
            Integer countedQuantity,
            Integer difference,
            boolean recounted,
            String note,
            List<SerialView> serials) {

        /** 장부 수량·차이를 비우고, 시리얼은 넣은 것(장부에만 있는 것 말고)만 대조 결과 없이 남긴다. */
        LineView withoutBook() {
            List<SerialView> entered = serials.stream()
                    .filter(s -> s.result() != SerialResult.MISSING)
                    .map(s -> new SerialView(s.serialNo(), null, null))
                    .toList();
            return new LineView(
                    id,
                    product,
                    serialManaged,
                    location,
                    stockCondition,
                    ownerType,
                    ownerPartner,
                    null,
                    countedQuantity,
                    null,
                    recounted,
                    note,
                    entered);
        }
    }

    /**
     * 시리얼 대조 (재고 원장 처리 규칙 12.2).
     *
     * @param serialNo 미확인 장비·읽지 못한 시리얼이면 null
     * @param equipmentId 장부에 있던 장비. 실물에만 있거나 숨겼으면 null
     * @param result {@code MATCHED} 맞음, {@code MISSING} 장부에만 있음(승인하면 분실), {@code UNEXPECTED} 실물에만 있음(승인하면 +1). 숨겼으면 null
     */
    public record SerialView(String serialNo, UUID equipmentId, SerialResult result) {}
}
