package kr.co.unipoint.asset.project.web;

import java.util.Arrays;
import java.util.List;
import kr.co.unipoint.asset.project.application.TradeDocumentView;
import kr.co.unipoint.asset.project.application.TradeLineView;
import kr.co.unipoint.asset.project.domain.TradeDocumentStatus;
import kr.co.unipoint.asset.project.domain.TradeRoute;
import kr.co.unipoint.asset.project.domain.TradeType;

/**
 * 거래 문서 품목 내보내기의 열 (TB11). 품목 하나가 한 줄이고 문서 정보를 앞에 붙인다. 구분·상태·경로 이름은 화면 코드표({@code projects.ts})를 옮겨 둔
 * 것이라 화면 이름이 바뀌면 같이 고친다. 품목에는 단가가 없어 금액 열은 없다.
 */
final class TradeLineCsv {

    static final List<String> HEADER = List.of(
            "문서번호",
            "문서일",
            "구분",
            "상태",
            "프로젝트 코드",
            "프로젝트명",
            "거래처",
            "줄 번호",
            "Item Code",
            "제품명",
            "단위",
            "수량",
            "처리 수량",
            "마감 수량",
            "잔량",
            "경로",
            "품목 메모");

    private TradeLineCsv() {}

    /** 처리 수량은 기준일 이전 처리를 더한 값이다(화면의 "처리"와 같다). */
    static List<Object> row(TradeDocumentView document, TradeLineView line) {
        return Arrays.asList(
                document.documentNo(),
                document.documentDate(),
                tradeType(document.tradeType()),
                status(document.status()),
                document.project().projectCode(),
                document.project().projectName(),
                document.partner().partnerName(),
                line.lineNo(),
                line.product().itemCode(),
                line.product().productName(),
                line.product().unit(),
                line.quantity(),
                line.openingFulfilledQuantity() + line.fulfilledQuantity(),
                line.closedQuantity(),
                line.remainingQuantity(),
                route(line.route()),
                line.note());
    }

    static String tradeType(TradeType type) {
        return switch (type) {
            case PURCHASE -> "발주서";
            case SALES -> "매출서";
            case PRE_ORDER -> "선발주";
        };
    }

    static String status(TradeDocumentStatus status) {
        return switch (status) {
            case DRAFT -> "작성 중";
            case CONFIRMED -> "확정";
            case COMPLETED -> "완료";
            case CANCELLED -> "취소";
        };
    }

    static String route(TradeRoute route) {
        return switch (route) {
            case WAREHOUSE -> "창고 경유";
            case DIRECT -> "현장 직납";
        };
    }
}
