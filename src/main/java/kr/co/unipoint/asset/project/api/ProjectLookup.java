package kr.co.unipoint.asset.project.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 다른 모듈이 프로젝트·거래 문서를 가리킬 때 쓰는 확인. 다른 모듈은 project 스키마에 쓰지 않는다. 구현은 project. */
public interface ProjectLookup {

    /** 프로젝트 행을 공유 잠금(FOR SHARE)한다. 잠근 동안 프로젝트 삭제가 기다린다. 없거나 삭제됐으면 false. 호출하는 쪽 트랜잭션 안에서 부른다. */
    boolean lockExists(UUID projectId);

    /** 프로젝트 행을 공유 잠금(FOR SHARE)하고 상태를 준다. 잠근 동안 상태 바꾸기·삭제가 기다린다. 없거나 삭제됐으면 빈 값. */
    Optional<ProjectState> lockState(UUID projectId);

    /**
     * @param status {@code ACTIVE}·{@code COMPLETED}·{@code CANCELLED}
     * @param stock 스탁 상시 프로젝트인지(INV-65)
     */
    record ProjectState(UUID id, String status, boolean stock) {}

    /** 삭제되지 않은 거래 문서. */
    Optional<DocumentRef> findDocument(UUID documentId);

    /** 삭제되지 않은 거래 문서 행을 공유 잠금(FOR SHARE)한다. 잠근 동안 문서 삭제가 기다린다. 호출하는 쪽 트랜잭션 안에서 부른다. */
    Optional<DocumentRef> lockDocument(UUID documentId);

    /** @param tradeType {@code PURCHASE}·{@code SALES}·{@code PRE_ORDER} */
    record DocumentRef(UUID id, UUID projectId, String tradeType) {}

    /**
     * 거래 문서 행을 공유 잠금(FOR SHARE)하고 단가를 넣는 데 필요한 것을 준다. 잠근 동안 문서 수정·취소·삭제가 기다린다. 없거나 삭제됐으면 빈 값. 호출하는 쪽
     * 트랜잭션 안에서 부른다.
     */
    Optional<PricingDocument> lockForPricing(UUID documentId);

    /**
     * @param status {@code DRAFT}·{@code CONFIRMED}·{@code COMPLETED}·{@code CANCELLED}
     * @param lineIds 빼지 않은 품목
     */
    record PricingDocument(UUID id, String status, LocalDate documentDate, List<UUID> lineIds) {}
}
