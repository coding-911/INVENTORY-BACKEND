package kr.co.unipoint.asset.loan.application;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kr.co.unipoint.asset.common.api.BusinessException;
import kr.co.unipoint.asset.common.api.ErrorCode;
import kr.co.unipoint.asset.inventory.api.InventoryCommands;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanIssueLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.LoanReceiptLine;
import kr.co.unipoint.asset.inventory.api.InventoryCommands.TempInstallLine;
import kr.co.unipoint.asset.inventory.api.StockCondition;
import kr.co.unipoint.asset.loan.domain.LoanApprovalStatus;
import kr.co.unipoint.asset.loan.domain.LoanDirection;
import kr.co.unipoint.asset.loan.domain.LoanDocument;
import kr.co.unipoint.asset.loan.domain.LoanDocumentRepository;
import kr.co.unipoint.asset.loan.domain.LoanLine;
import kr.co.unipoint.asset.loan.domain.LoanStatus;
import kr.co.unipoint.asset.loan.domain.SettlementMethod;
import kr.co.unipoint.asset.project.api.ProjectLookup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대차 이동: 차입 받기·대여 출고·빌려 온 장비 임시 설치 (API 목록 "차입 받기", "대여 출고", "빌려 온 장비 임시 설치", 재고 원장 처리 규칙 13절). 대차 문서를
 * 먼저 잠그고(현재 재고보다 먼저) 대차 쪽을 본 뒤 원장은 {@link InventoryCommands}로 쓴다. 받기·대여 출고는 대차 품목의 받은·내보낸 수량을 올리고(#89), 그
 * 처리의 취소가 내린다({@link LoanTransactionReversals}). 임시 설치는 차입 잔량을 바꾸지 않는다.
 */
@Service
public class LoanMovementService {

    private final LoanDocumentRepository documents;
    private final LoanMovementQueries movements;
    private final ProjectLookup projects;
    private final InventoryCommands inventory;

    LoanMovementService(
            LoanDocumentRepository documents,
            LoanMovementQueries movements,
            ProjectLookup projects,
            InventoryCommands inventory) {
        this.documents = documents;
        this.movements = movements;
        this.projects = projects;
        this.inventory = inventory;
    }

    /** @param locationId 자사 창고 위치, 또는 ③ 방식이면 고객사 현장(그때 projectId 필수) */
    public record Receive(
            LocalDate businessDate, UUID locationId, UUID projectId, String note, List<ReceiveLine> lines) {}

    /** @param serialNos 시리얼 제품이면 수량만큼(모르면 빈 값). 아니면 비운다 */
    public record ReceiveLine(UUID loanLineId, StockCondition stockCondition, int quantity, List<String> serialNos) {}

    /** @param toLocationId 빌려 가는 업체의 대여처 위치 */
    public record Issue(LocalDate businessDate, UUID toLocationId, String note, List<IssueLine> lines) {}

    public record IssueLine(UUID loanLineId, UUID fromLocationId, int quantity, List<UUID> equipmentIds) {}

    public record TempInstall(
            LocalDate businessDate, UUID projectId, UUID siteLocationId, String note, List<TempInstallItem> lines) {}

    public record TempInstallItem(UUID productId, UUID fromLocationId, int quantity, List<UUID> equipmentIds) {}

    /**
     * 차입 받기. 검사 순서: 대차 문서(없음 404, 차입·진행 중이 아님 {@code LOAN_STATE_INVALID}) → 대차 품목(문서에 없음 400, 남은 수량 초과 {@code
     * LOAN_EXCEEDS_REMAINING}) → 고객사 현장이면 프로젝트(없음·진행 중 아님 400) → 재고 처리({@link InventoryCommands#loanReceive}).
     */
    @Transactional
    public UUID receive(UUID loanId, Receive request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LoanDocument document = lock(loanId);
        if (document.direction() != LoanDirection.IN || document.status() != LoanStatus.OPEN) {
            throw stateInvalid("진행 중인 차입 문서만 받을 수 있습니다", document);
        }
        List<LoanLine> lines = lines(
                document, request.lines().stream().map(ReceiveLine::loanLineId).toList());
        checkRemaining(
                lines, request.lines().stream().map(ReceiveLine::quantity).toList());
        if (request.projectId() != null) {
            checkProject(request.projectId());
        }
        UUID transactionId = inventory.loanReceive(
                new InventoryCommands.LoanReceipt(
                        request.businessDate(),
                        document.id(),
                        document.partnerId(),
                        request.locationId(),
                        request.projectId(),
                        document.settlementMethod() == SettlementMethod.RETURN_ORIGINAL,
                        request.note(),
                        IntStream.range(0, lines.size())
                                .mapToObj(i -> {
                                    ReceiveLine line = request.lines().get(i);
                                    return new LoanReceiptLine(
                                            line.loanLineId(),
                                            lines.get(i).productId(),
                                            line.stockCondition(),
                                            line.quantity(),
                                            line.serialNos());
                                })
                                .toList()),
                requestId,
                canCorrectRecords,
                actorId);
        move(
                document,
                lines,
                request.lines().stream().map(ReceiveLine::quantity).toList());
        return transactionId;
    }

    /**
     * 대여 출고. 검사 순서: 대차 문서(없음 404, 대여·진행 중이 아니거나 승인 전 {@code LOAN_STATE_INVALID}, INV-41) → 대차 품목(문서에 없음 400, 남은 수량
     * 초과 {@code LOAN_EXCEEDS_REMAINING}) → 재고 처리({@link InventoryCommands#loanIssue}: 자사 소유 정상 재고만, 배정은 {@code
     * ALLOCATION_SHORTAGE}).
     */
    @Transactional
    public UUID issue(UUID loanId, Issue request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LoanDocument document = lock(loanId);
        if (document.direction() != LoanDirection.OUT || document.status() != LoanStatus.OPEN) {
            throw stateInvalid("진행 중인 대여 문서만 내보낼 수 있습니다", document);
        }
        if (!document.preCutover() && document.approvalStatus() != LoanApprovalStatus.APPROVED) {
            throw stateInvalid("승인된 대여만 내보낼 수 있습니다(INV-41)", document);
        }
        List<LoanLine> lines = lines(
                document, request.lines().stream().map(IssueLine::loanLineId).toList());
        List<Integer> quantities =
                request.lines().stream().map(IssueLine::quantity).toList();
        checkRemaining(lines, quantities);
        UUID transactionId = inventory.loanIssue(
                new InventoryCommands.LoanIssue(
                        request.businessDate(),
                        document.id(),
                        document.partnerId(),
                        request.toLocationId(),
                        request.note(),
                        IntStream.range(0, lines.size())
                                .mapToObj(i -> {
                                    IssueLine line = request.lines().get(i);
                                    return new LoanIssueLine(
                                            line.loanLineId(),
                                            lines.get(i).productId(),
                                            line.fromLocationId(),
                                            line.quantity(),
                                            line.equipmentIds());
                                })
                                .toList()),
                requestId,
                canCorrectRecords,
                actorId);
        move(document, lines, quantities);
        return transactionId;
    }

    /**
     * ③ 방식으로 빌린 창고 재고를 고객사 현장에 임시 설치한다(INV-40). 검사 순서: 대차 문서(없음 404, ③ 방식 차입·진행 중이 아님 {@code
     * LOAN_STATE_INVALID}) → 제품이 대차 품목에 없음 400 → 장비가 이 대차로 받은 것이 아님 400 → 프로젝트 → 재고 처리({@link
     * InventoryCommands#tempInstall}).
     */
    @Transactional
    public UUID tempInstall(
            UUID loanId, TempInstall request, String requestId, boolean canCorrectRecords, UUID actorId) {
        LoanDocument document = lock(loanId);
        if (document.direction() != LoanDirection.IN
                || document.status() != LoanStatus.OPEN
                || document.settlementMethod() != SettlementMethod.RETURN_ORIGINAL) {
            throw stateInvalid("원물 반환(③) 방식의 진행 중인 차입만 임시 설치합니다. ①② 방식은 창고 출고를 씁니다", document);
        }
        Set<UUID> products = document.lines().stream().map(LoanLine::productId).collect(Collectors.toSet());
        for (int i = 0; i < request.lines().size(); i++) {
            if (!products.contains(request.lines().get(i).productId())) {
                throw BusinessException.invalidField(
                        "lines[" + i + "].productId", "LOAN_MISMATCH", "이 대차의 품목에 없는 제품입니다");
            }
        }
        List<UUID> equipmentIds = request.lines().stream()
                .flatMap(line -> line.equipmentIds().stream())
                .toList();
        if (!equipmentIds.isEmpty()) {
            Set<UUID> received = movements.receivedEquipment(document.id(), equipmentIds);
            for (int i = 0; i < request.lines().size(); i++) {
                for (UUID equipmentId : request.lines().get(i).equipmentIds()) {
                    if (!received.contains(equipmentId)) {
                        throw BusinessException.invalidField(
                                "lines[" + i + "].equipmentIds", "LOAN_MISMATCH", "이 대차로 받은 장비가 아닙니다");
                    }
                }
            }
        }
        checkProject(request.projectId());
        return inventory.tempInstall(
                new InventoryCommands.TempInstall(
                        request.businessDate(),
                        document.id(),
                        document.partnerId(),
                        request.projectId(),
                        request.siteLocationId(),
                        request.note(),
                        request.lines().stream()
                                .map(line -> new TempInstallLine(
                                        line.productId(), line.fromLocationId(), line.quantity(), line.equipmentIds()))
                                .toList()),
                requestId,
                canCorrectRecords,
                actorId);
    }

    private LoanDocument lock(UUID loanId) {
        return documents.findForUpdate(loanId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /** 요청 줄마다 문서의 대차 품목(빼지 않은 것). 없으면 400. */
    private static List<LoanLine> lines(LoanDocument document, List<UUID> loanLineIds) {
        return IntStream.range(0, loanLineIds.size())
                .mapToObj(i -> document.line(loanLineIds.get(i))
                        .orElseThrow(() -> BusinessException.invalidField(
                                "lines[" + i + "].loanLineId", "NOT_FOUND", "이 대차 문서의 품목이 아닙니다")))
                .toList();
    }

    /** 대차 품목마다 요청 수량 합이 남은 수량(수량 − 받은·내보낸 수량)을 넘으면 {@code LOAN_EXCEEDS_REMAINING}. */
    static void checkRemaining(List<LoanLine> lines, List<Integer> quantities) {
        Map<LoanLine, Integer> requested = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            requested.merge(lines.get(i), quantities.get(i), Integer::sum);
        }
        requested.forEach((line, quantity) -> {
            if (quantity > line.movableQuantity()) {
                throw exceedsRemaining(line, quantity);
            }
        });
    }

    static BusinessException exceedsRemaining(LoanLine line, int requested) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("loanLineId", line.id());
        details.put("lineNo", line.lineNo());
        details.put("remainingQuantity", line.movableQuantity());
        details.put("requested", requested);
        return new BusinessException(ErrorCode.LOAN_EXCEEDS_REMAINING, null, "#89", details);
    }

    private void move(LoanDocument document, List<LoanLine> lines, List<Integer> quantities) {
        for (int i = 0; i < lines.size(); i++) {
            document.move(lines.get(i), quantities.get(i));
        }
        documents.saveAndFlush(document);
    }

    private void checkProject(UUID projectId) {
        ProjectLookup.ProjectState state = projects.lockState(projectId)
                .orElseThrow(() -> BusinessException.invalidField("projectId", "NOT_FOUND", "없는 프로젝트입니다"));
        if (!"ACTIVE".equals(state.status())) {
            throw BusinessException.invalidField("projectId", "PROJECT_CLOSED", "완료·취소된 프로젝트입니다");
        }
    }

    static BusinessException stateInvalid(String message, LoanDocument document) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("direction", document.direction());
        details.put("status", document.status());
        details.put("settlementMethod", document.settlementMethod());
        if (document.approvalStatus() != null) {
            details.put("approvalStatus", document.approvalStatus());
        }
        return new BusinessException(ErrorCode.LOAN_STATE_INVALID, message, "INV-39", details);
    }
}
