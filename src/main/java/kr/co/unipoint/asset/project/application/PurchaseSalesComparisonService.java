package kr.co.unipoint.asset.project.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.product.api.ProductLookup;
import kr.co.unipoint.asset.product.api.ProductSnapshot;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonItem;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonLine;
import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonResult;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;
import kr.co.unipoint.asset.project.domain.CopySourceLine;
import kr.co.unipoint.asset.project.domain.TradeDocument;
import kr.co.unipoint.asset.project.domain.TradeDocumentChange;
import kr.co.unipoint.asset.project.domain.TradeDocumentChangeRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentRepository;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeLine;
import kr.co.unipoint.asset.project.domain.TradeLineFields;
import kr.co.unipoint.asset.project.domain.TradeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 프로젝트의 매입·매출 비교와 한쪽에만 있는 품목을 반대쪽 문서로 복사 (API 목록 "매입·매출 비교", PRJ-04). 매입 쪽은 매입·선발주 문서다. 재고는 바뀌지 않는다.
 */
@Service
public class PurchaseSalesComparisonService {

    private final TradeDocumentRepository documents;
    private final TradeDocumentChangeRepository changes;
    private final ProjectQueries projects;
    private final TradeDocumentQueries queries;
    private final ProductLookup products;

    PurchaseSalesComparisonService(
            TradeDocumentRepository documents,
            TradeDocumentChangeRepository changes,
            ProjectQueries projects,
            TradeDocumentQueries queries,
            ProductLookup products) {
        this.documents = documents;
        this.changes = changes;
        this.projects = projects;
        this.queries = queries;
        this.products = products;
    }

    /**
     * 제품별로 매입·매출 수량을 맞춰 본다. 프로젝트 하나의 품목이라 한 번에 읽어 제품별로 묶는다. 검사 순서: 프로젝트 없음 404 → 문서가 이 프로젝트의 그 쪽
     * 문서가 아님(400).
     *
     * @param diffOnly true면 수량이 맞는 제품은 뺀다
     * @param purchaseDocumentId 주면 매입 쪽은 이 문서만
     * @param salesDocumentId 주면 매출 쪽은 이 문서만
     */
    @Transactional(readOnly = true)
    public PurchaseSalesComparisonView compare(
            UUID projectId, boolean diffOnly, UUID purchaseDocumentId, UUID salesDocumentId) {
        projects.findById(projectId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        checkSide(projectId, purchaseDocumentId, true, "purchaseDocumentId");
        checkSide(projectId, salesDocumentId, false, "salesDocumentId");
        Map<UUID, Group> groups = new LinkedHashMap<>();
        for (ComparisonSourceLine source :
                queries.findComparisonLines(projectId, purchaseDocumentId, salesDocumentId)) {
            Group group = groups.computeIfAbsent(source.product().id(), id -> new Group(source.product()));
            if (isPurchaseSide(source.line().document().tradeType())) {
                group.purchaseLines.add(source.line());
            } else {
                group.salesLines.add(source.line());
            }
        }
        List<ComparisonItem> items = groups.values().stream()
                .map(Group::toItem)
                .filter(item -> !diffOnly || item.result() != ComparisonResult.MATCH)
                .toList();
        return new PurchaseSalesComparisonView(items);
    }

    /**
     * 비교에서 고른 품목을 반대쪽 문서 하나에 새 품목으로 더한다(제품·경로·잔량 마감한 수량을 뺀 수량). 작성 중이 아닌 문서에 더하면 변경 이력에 남긴다. 검사 순서:
     * 대상 문서 없음 404 → version → 프로젝트·상태(작성 중·확정만 {@code TRADE_DOCUMENT_STATE_INVALID}) → 원본 품목(없음·다른 프로젝트·취소 문서·같은
     * 쪽 400) → 같은 제품 두 번(400) → 제품({@code PRODUCT_INACTIVE}, INV-70) → 대상에 같은 제품({@code TRADE_LINE_DUPLICATE_PRODUCT}).
     *
     * @return 복사 뒤의 비교(필터 없음)
     */
    @Transactional
    public PurchaseSalesComparisonView copyLines(
            UUID projectId, List<UUID> sourceLineIds, UUID targetDocumentId, int targetVersion, UUID actorId) {
        TradeDocument target =
                documents.findForUpdate(targetDocumentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        target.checkVersion(targetVersion);
        if (!target.projectId().equals(projectId)) {
            throw BusinessException.invalidField("targetDocumentId", "NOT_IN_PROJECT", "이 프로젝트의 문서가 아닙니다");
        }
        if (target.status() != TradeDocumentStatus.DRAFT && target.status() != TradeDocumentStatus.CONFIRMED) {
            throw new BusinessException(
                    ErrorCode.TRADE_DOCUMENT_STATE_INVALID, "작성 중·확정 문서에만 품목을 더할 수 있습니다", null, null);
        }
        Map<UUID, CopySourceLine> found = documents.findCopySources(sourceLineIds).stream()
                .collect(Collectors.toMap(CopySourceLine::id, line -> line));
        boolean targetPurchase = isPurchaseSide(target.tradeType());
        List<CopySourceLine> sources = new ArrayList<>();
        Set<UUID> productIds = new LinkedHashSet<>();
        for (int i = 0; i < sourceLineIds.size(); i++) {
            String field = "sourceLineIds[" + i + "]";
            CopySourceLine source = found.get(sourceLineIds.get(i));
            if (source == null || !source.projectId().equals(projectId)) {
                throw BusinessException.invalidField(field, "NOT_FOUND", "이 프로젝트의 품목이 아닙니다");
            }
            if (source.status() == TradeDocumentStatus.CANCELLED) {
                throw BusinessException.invalidField(field, "CANCELLED", "취소된 문서의 품목은 복사할 수 없습니다");
            }
            if (isPurchaseSide(source.tradeType()) == targetPurchase) {
                throw BusinessException.invalidField(field, "SAME_SIDE", "반대쪽 문서의 품목만 복사할 수 있습니다");
            }
            if (source.quantity() <= 0) {
                throw BusinessException.invalidField(field, "NO_QUANTITY", "잔량을 마감해 복사할 수량이 없습니다");
            }
            if (!productIds.add(source.productId())) {
                throw BusinessException.invalidField(field, "DUPLICATE_PRODUCT", "같은 제품의 품목을 두 번 고를 수 없습니다");
            }
            sources.add(source);
        }
        Map<UUID, ProductSnapshot> snapshots = products.lockForStock(productIds);
        for (CopySourceLine source : sources) {
            ProductSnapshot product = snapshots.get(source.productId());
            if (product == null || !product.active()) {
                throw new BusinessException(
                        ErrorCode.PRODUCT_INACTIVE, null, "INV-70", Map.of("productId", source.productId()));
            }
        }
        for (TradeLine line : target.lines()) {
            if (productIds.contains(line.productId())) {
                throw new BusinessException(
                        ErrorCode.TRADE_LINE_DUPLICATE_PRODUCT,
                        null,
                        null,
                        Map.of("lineId", line.id(), "lineNo", line.lineNo(), "productId", line.productId()));
            }
        }

        // native 조회는 먼저 flush하므로 바꾸기 전에 읽어야 version이 한 번만 오른다.
        int lineNo = documents.maxLineNo(targetDocumentId) + 1;
        List<TradeLine> added = new ArrayList<>();
        for (CopySourceLine source : sources) {
            added.add(target.addLine(
                    lineNo++,
                    new TradeLineFields(source.productId(), source.quantity(), source.route(), null),
                    actorId));
        }
        documents.saveAndFlush(target);
        if (target.status() != TradeDocumentStatus.DRAFT) {
            changes.saveAll(added.stream()
                    .map(line -> TradeDocumentChange.of(
                            targetDocumentId, line.id(), "lineAdded", null, line.quantity(), actorId))
                    .toList());
        }
        return compare(projectId, false, null, null);
    }

    /** 주었으면 이 프로젝트의 그 쪽(매입이면 매입·선발주) 문서여야 한다. 삭제된 문서는 없는 것으로 본다. */
    private void checkSide(UUID projectId, UUID documentId, boolean purchase, String field) {
        if (documentId == null) {
            return;
        }
        boolean ok = documents
                .findById(documentId)
                .filter(document -> document.projectId().equals(projectId))
                .filter(document -> isPurchaseSide(document.tradeType()) == purchase)
                .isPresent();
        if (!ok) {
            throw BusinessException.invalidField(
                    field, "NOT_IN_PROJECT", purchase ? "이 프로젝트의 매입·선발주 문서가 아닙니다" : "이 프로젝트의 매출 문서가 아닙니다");
        }
    }

    private static boolean isPurchaseSide(TradeType type) {
        return type != TradeType.SALES;
    }

    private static final class Group {

        private final ProductRef product;
        private final List<ComparisonLine> purchaseLines = new ArrayList<>();
        private final List<ComparisonLine> salesLines = new ArrayList<>();

        Group(ProductRef product) {
            this.product = product;
        }

        ComparisonItem toItem() {
            int purchase =
                    purchaseLines.stream().mapToInt(ComparisonLine::quantity).sum();
            int sales = salesLines.stream().mapToInt(ComparisonLine::quantity).sum();
            ComparisonResult result;
            if (sales == 0) {
                result = ComparisonResult.PURCHASE_ONLY;
            } else if (purchase == 0) {
                result = ComparisonResult.SALES_ONLY;
            } else if (purchase == sales) {
                result = ComparisonResult.MATCH;
            } else {
                result = ComparisonResult.QUANTITY_DIFF;
            }
            return new ComparisonItem(
                    product,
                    purchase,
                    sales,
                    Math.max(purchase - sales, 0),
                    Math.max(sales - purchase, 0),
                    result,
                    List.copyOf(purchaseLines),
                    List.copyOf(salesLines));
        }
    }
}
