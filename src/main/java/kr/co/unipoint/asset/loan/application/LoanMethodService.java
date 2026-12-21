package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.delivery.api.SiteDeliveries;
import kr.co.unipoint.asset.delivery.api.SiteDeliveries.SiteDelivery;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChange;
import kr.co.unipoint.asset.loan.domain.LoanDocumentChangeRepository;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 정산 방식 바꾸기 (API 목록 "정산 방식 바꾸기", 재고 원장 처리 규칙 13.9). */
@Service
public class LoanMethodService {

    private final LoanDocumentRepository documents;
    private final LoanDocumentChangeRepository changes;
    private final LoanMovementQueries movements;
    private final SiteDeliveries siteDeliveries;

    LoanMethodService(
            LoanDocumentRepository documents,
            LoanDocumentChangeRepository changes,
            LoanMovementQueries movements,
            SiteDeliveries siteDeliveries) {
        this.documents = documents;
        this.changes = changes;
        this.movements = movements;
        this.siteDeliveries = siteDeliveries;
    }

    /**
     * @param lines ③ 차입을 ①②로 바꿀 때 임시 설치된 재고를 납품으로 바꿀 매출 품목. 아니면 비운다
     */
    public record MethodChange(
            int version,
            SettlementMethod settlementMethod,
            String reason,
            LocalDate businessDate,
            UUID tradeDocumentId,
            String place,
            String note,
            List<SiteDeliveries.Line> lines) {

        public MethodChange {
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    /**
     * 정산 방식을 바꾸고 사유를 변경 이력에 남긴다. 차입을 ③에서 ①②로 바꾸면 이 대차로 고객사 현장에 임시 설치된 재고를 같은 트랜잭션에서 매출 납품으로 바꾼다
     * ({@link SiteDeliveries#deliverInstalled}).
     *
     * <p>검사 순서: 없음 404 → version → 진행 중·정산 전(정산한 수량·승인 대기 정산 없음)이 아니면 {@code LOAN_STATE_INVALID} → 같은 방식 400 →
     * 납품 전환 줄이 있는데 ③ 차입을 ①②로 바꾸는 것이 아니면 400 → (차입 ①에서 바꾸면) 활성 차입 상환 배정 {@code LOAN_STATE_INVALID} → (차입을 ③으로
     * 바꾸면) 차입 직납·업체 재고에서 나간 장비 {@code LOAN_NO_PERMANENT_DELIVERY} → (③에서 ①②로) 임시 설치된 장비를 모두 골랐는지 400, 납품 날짜·매출
     * 문서 → 창고 출고의 검사 → 고객사 현장에 이 업체 재고가 ③ 차입 몫보다 많이 남으면 400 → (③으로) 업체 재고가 ③ 차입 몫보다 적으면 {@code
     * LOAN_NO_PERMANENT_DELIVERY}.
     */
    @Transactional
    public void change(UUID id, MethodChange change, String requestId, boolean canCorrectRecords, UUID actorId) {
        LoanDocument document =
                documents.findForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        document.checkVersion(change.version());
        if (document.status() != LoanStatus.OPEN) {
            throw LoanMovementService.stateInvalid("진행 중인 대차만 정산 방식을 바꿉니다", document);
        }
        if (document.pendingSettlement() != null
                || document.lines().stream().anyMatch(line -> line.settledQuantity() > 0)) {
            throw LoanMovementService.stateInvalid("정산한 대차는 정산 방식을 바꿀 수 없습니다. 정산을 먼저 취소합니다", document);
        }
        SettlementMethod from = document.settlementMethod();
        SettlementMethod to = change.settlementMethod();
        if (from == to) {
            throw BusinessException.invalidField("settlementMethod", "UNCHANGED", "지금 정산 방식과 같습니다");
        }
        boolean borrowed = document.direction() == LoanDirection.IN;
        boolean installedOut = borrowed && from == SettlementMethod.RETURN_ORIGINAL;
        if (!change.lines().isEmpty() && !installedOut) {
            throw BusinessException.invalidField("lines", "NOT_ALLOWED", "임시 설치 납품 전환은 원물 반환 차입을 현물·거래 전환으로 바꿀 때만 합니다");
        }
        if (borrowed && from == SettlementMethod.IN_KIND) {
            int allocations = movements.activeRepayAllocations(id);
            if (allocations > 0) {
                throw new BusinessException(
                        ErrorCode.LOAN_STATE_INVALID,
                        "차입 상환 배정이 있는 대차는 정산 방식을 바꿀 수 없습니다. 배정을 먼저 풉니다",
                        "INV-39",
                        Map.of("repayAllocations", allocations));
            }
        }
        if (borrowed && to == SettlementMethod.RETURN_ORIGINAL) {
            checkStillHeld(document);
        }
        if (installedOut) {
            checkInstalledChosen(id, change);
        }

        document.changeSettlementMethod(to, actorId);
        documents.saveAndFlush(document);
        changes.saveAllAndFlush(
                List.of(LoanDocumentChange.of(id, null, "settlementMethod", from, to, change.reason(), actorId)));
        if (!change.lines().isEmpty()) {
            siteDeliveries.deliverInstalled(
                    new SiteDelivery(
                            change.businessDate(),
                            change.tradeDocumentId(),
                            change.place(),
                            change.note(),
                            document.partnerId(),
                            change.lines()),
                    requestId,
                    canCorrectRecords,
                    actorId);
        }
        if (installedOut) {
            for (UUID productId : products(document)) {
                LoanMovementQueries.Coverage site = movements.siteCoverage(document.partnerId(), productId);
                if (site.held() > site.owed()) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("productId", productId);
                    details.put("siteQuantity", site.held());
                    details.put("returnOriginalQuantity", site.owed());
                    throw new BusinessException(
                            ErrorCode.VALIDATION_FAILED, "고객사 현장에 임시 설치된 이 대차 재고를 모두 납품으로 바꿔야 합니다", "INV-40", details);
                }
            }
        }
        if (borrowed && to == SettlementMethod.RETURN_ORIGINAL) {
            for (UUID productId : products(document)) {
                LoanMovementQueries.Coverage coverage =
                        movements.returnOriginalCoverage(document.partnerId(), productId);
                if (coverage.held() < coverage.owed()) {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("productId", productId);
                    details.put("heldQuantity", coverage.held());
                    details.put("returnOriginalQuantity", coverage.owed());
                    throw new BusinessException(ErrorCode.LOAN_NO_PERMANENT_DELIVERY, null, "INV-40", details);
                }
            }
        }
    }

    /** ③은 영구 납품할 수 없으므로 차입 직납했거나 받은 장비가 업체 재고에서 나갔으면 ③으로 바꾸지 못한다(INV-40). */
    private void checkStillHeld(LoanDocument document) {
        if (movements.hasDirectDelivery(document.id())) {
            throw new BusinessException(
                    ErrorCode.LOAN_NO_PERMANENT_DELIVERY,
                    "차입 직납한 대차는 원물 반환으로 바꿀 수 없습니다",
                    "INV-40",
                    Map.of("loanId", document.id()));
        }
        Set<UUID> released = new TreeSet<>(movements.releasedEquipment(document.id()));
        if (!released.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.LOAN_NO_PERMANENT_DELIVERY,
                    "이 대차로 받은 장비가 이미 나갔습니다",
                    "INV-40",
                    Map.of("equipmentIds", List.copyOf(released)));
        }
    }

    /** 이 대차로 임시 설치된 장비를 빠짐없이, 그것만 골랐는지. 줄이 있으면 납품 날짜와 매출 문서가 있어야 한다. */
    private void checkInstalledChosen(UUID id, MethodChange change) {
        Set<UUID> installed = new TreeSet<>(movements.installedEquipment(id));
        Set<UUID> chosen = change.lines().stream()
                .flatMap(line -> line.equipmentIds().stream())
                .collect(Collectors.toCollection(TreeSet::new));
        if (!installed.equals(chosen)) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("installedEquipmentIds", List.copyOf(installed));
            details.put(
                    "missing",
                    installed.stream().filter(e -> !chosen.contains(e)).toList());
            details.put(
                    "notInstalled",
                    chosen.stream().filter(e -> !installed.contains(e)).toList());
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED, "이 대차로 임시 설치된 장비를 모두, 그것만 납품으로 바꿉니다", "INV-40", details);
        }
        if (!change.lines().isEmpty()) {
            if (change.businessDate() == null) {
                throw BusinessException.invalidField("businessDate", "REQUIRED", "납품 날짜를 넣습니다");
            }
            if (change.tradeDocumentId() == null) {
                throw BusinessException.invalidField("tradeDocumentId", "REQUIRED", "매출서를 고릅니다");
            }
        }
    }

    private static Set<UUID> products(LoanDocument document) {
        return document.lines().stream().map(LoanLine::productId).collect(Collectors.toCollection(TreeSet::new));
    }
}
