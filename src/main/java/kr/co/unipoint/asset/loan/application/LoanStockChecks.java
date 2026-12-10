package kr.co.unipoint.asset.loan.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.LoanStock;
import kr.co.unipoint.asset.inventory.api.OwnerType;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import org.springframework.stereotype.Component;

/** {@link LoanStock}의 loan 구현: 대차에 연결한 초기 재고와 ③ 원물 반환 차입분의 영구 출고 막기(INV-40·60). */
@Component
class LoanStockChecks implements LoanStock {

    private static final String INTERNAL = "INTERNAL";
    private static final String REPAIR = "REPAIR";
    private static final String LOAN_OUT = "LOAN_OUT";
    private static final String CUSTOMER_SITE = "CUSTOMER_SITE";

    private final LoanDocumentRepository documents;
    private final LoanMovementQueries movements;

    LoanStockChecks(LoanDocumentRepository documents, LoanMovementQueries movements) {
        this.documents = documents;
        this.movements = movements;
    }

    @Override
    public Map<UUID, UUID> linkOpening(List<OpeningLink> links) {
        Map<UUID, LoanDocument> byLine =
                lockByLines(links.stream().map(OpeningLink::loanLineId).toList());
        Map<LoanLine, Integer> requested = new LinkedHashMap<>();
        Map<LoanLine, LoanDocument> documentOf = new LinkedHashMap<>();
        Map<UUID, UUID> result = new LinkedHashMap<>();
        for (OpeningLink link : links) {
            LoanDocument document = byLine.get(link.loanLineId());
            LoanLine line =
                    document == null ? null : document.line(link.loanLineId()).orElse(null);
            if (line == null) {
                throw BusinessException.invalidField(link.field(), "NOT_FOUND", "없는 대차 품목입니다");
            }
            if (!document.preCutover() || document.status() != LoanStatus.OPEN) {
                throw LoanMovementService.stateInvalid("진행 중인 기준일 전 대차에만 초기 재고를 연결합니다", document);
            }
            checkMatch(link, document, line);
            requested.merge(line, link.quantity(), Integer::sum);
            documentOf.put(line, document);
            result.put(line.id(), document.id());
        }
        requested.forEach((line, quantity) -> {
            if (quantity > line.movableQuantity()) {
                throw LoanMovementService.exceedsRemaining(line, quantity);
            }
        });
        requested.forEach((line, quantity) -> documentOf.get(line).move(line, quantity));
        documentOf.values().stream().distinct().forEach(documents::saveAndFlush);
        return result;
    }

    @Override
    public void checkPermanentOut(List<ThirdPartyOut> lines) {
        List<UUID> equipmentIds =
                lines.stream().flatMap(line -> line.equipmentIds().stream()).toList();
        if (!equipmentIds.isEmpty()) {
            Set<UUID> blocked = new TreeSet<>(movements.returnOriginalEquipment(equipmentIds));
            if (!blocked.isEmpty()) {
                throw new BusinessException(
                        ErrorCode.LOAN_NO_PERMANENT_DELIVERY,
                        null,
                        "INV-40",
                        Map.of("equipmentIds", new ArrayList<>(blocked)));
            }
        }
        lines.stream()
                .filter(line -> line.equipmentIds().isEmpty())
                .map(line -> List.of(line.ownerPartnerId(), line.productId()))
                .distinct()
                .forEach(key -> {
                    LoanMovementQueries.Coverage coverage = movements.returnOriginalCoverage(key.get(0), key.get(1));
                    if (coverage.held() < coverage.owed()) {
                        Map<String, Object> details = new LinkedHashMap<>();
                        details.put("productId", key.get(1));
                        details.put("ownerPartnerId", key.get(0));
                        details.put("heldQuantity", coverage.held());
                        details.put("returnOriginalQuantity", coverage.owed());
                        throw new BusinessException(ErrorCode.LOAN_NO_PERMANENT_DELIVERY, null, "INV-40", details);
                    }
                });
    }

    /** 품목이 있는 문서를 id 순서로 잠근다. */
    private Map<UUID, LoanDocument> lockByLines(List<UUID> lineIds) {
        Map<UUID, LoanDocument> byLine = new LinkedHashMap<>();
        for (UUID id : new TreeSet<>(documents.findIdsByLines(lineIds))) {
            documents
                    .findForUpdate(id)
                    .ifPresent(document -> document.lines().forEach(line -> byLine.put(line.id(), document)));
        }
        return byLine;
    }

    /**
     * 차입: 빌려준 업체 소유로 자사 창고·수리처, ③이면 고객사 현장(정상). 대여: 자사 소유로 그 업체의 대여처 위치(정상). 위치·상태 짝은 초기 재고가 본다.
     */
    private static void checkMatch(OpeningLink link, LoanDocument document, LoanLine line) {
        if (!line.productId().equals(link.productId())) {
            throw mismatch(link, "대차 품목과 제품이 다릅니다");
        }
        if (document.direction() == LoanDirection.IN) {
            if (link.ownerType() != OwnerType.THIRD_PARTY
                    || !document.partnerId().equals(link.ownerPartnerId())) {
                throw mismatch(link, "빌려 온 재고는 빌려준 업체 소유로 넣습니다");
            }
            boolean site = CUSTOMER_SITE.equals(link.locationType());
            boolean warehouse = INTERNAL.equals(link.locationType()) || REPAIR.equals(link.locationType());
            if (!warehouse && !(site && document.settlementMethod() == SettlementMethod.RETURN_ORIGINAL)) {
                throw mismatch(link, "빌려 온 재고는 자사 창고·수리처, 원물 반환(③) 방식이면 고객사 현장에 넣습니다");
            }
        } else {
            if (link.ownerType() != OwnerType.OWN) {
                throw mismatch(link, "빌려 준 재고는 자사 소유로 넣습니다");
            }
            if (!LOAN_OUT.equals(link.locationType()) || !document.partnerId().equals(link.locationPartnerId())) {
                throw mismatch(link, "빌려 준 재고는 빌려 간 업체의 대여처 위치에 넣습니다");
            }
            if (link.stockCondition() != StockCondition.AVAILABLE) {
                throw mismatch(link, "빌려 준 재고는 정상 상태로 넣습니다");
            }
        }
    }

    private static BusinessException mismatch(OpeningLink link, String message) {
        return BusinessException.invalidField(link.field(), "LOAN_MISMATCH", message);
    }
}
