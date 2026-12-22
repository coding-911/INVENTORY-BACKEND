package kr.co.unipoint.asset.equipment.web;

import java.util.Arrays;
import java.util.List;
import kr.co.unipoint.asset.equipment.application.EquipmentView;
import kr.co.unipoint.asset.equipment.domain.EquipmentStatus;
import kr.co.unipoint.asset.inventory.api.OwnerType;

/**
 * 장비 목록 내보내기의 열 (TB11). 열과 한글 이름은 장비 목록 화면과 같다. 상태 이름은 화면 코드표({@code equipment.ts})를 옮겨 둔 것이라 화면 이름이
 * 바뀌면 같이 고친다.
 */
final class EquipmentCsv {

    static final List<String> HEADER =
            List.of("시리얼", "상태", "Item Code", "제품명", "단위", "현재 위치", "소유", "납품처", "프로젝트", "마지막 처리일");

    private EquipmentCsv() {}

    static List<Object> row(EquipmentView e) {
        return Arrays.asList(
                e.serialNo() == null ? "미확인" : e.serialNo(),
                status(e.status()),
                e.product().itemCode(),
                e.product().productName(),
                e.product().unit(),
                e.currentLocation() == null
                        ? null
                        : e.currentLocation().locationCode() + " "
                                + e.currentLocation().locationName(),
                owner(e),
                e.deliveredPartner() == null ? null : e.deliveredPartner().partnerName(),
                e.project() == null
                        ? null
                        : e.project().projectCode() + " " + e.project().projectName(),
                e.lastEventDate());
    }

    private static String owner(EquipmentView e) {
        if (e.ownerType() == null) {
            return null;
        }
        return e.ownerType() == OwnerType.THIRD_PARTY
                ? "타사(" + (e.ownerPartner() == null ? "" : e.ownerPartner().partnerName()) + ")"
                : "자사";
    }

    static String status(EquipmentStatus status) {
        return switch (status) {
            case IN_STOCK -> "정상 재고";
            case INSPECTION -> "검수 대기";
            case DEFECTIVE -> "불량";
            case IN_REPAIR -> "수리 중";
            case ISSUED -> "출고";
            case DELIVERED -> "납품 완료";
            case TEMP_INSTALLED -> "임시 설치";
            case LOANED_OUT -> "대여 중";
            case LOST -> "분실";
            case REPLACED -> "교체됨";
            case DISPOSED -> "폐기";
            case RETURNED_TO_SUPPLIER -> "공급사 반품";
            case TRANSFERRED_OUT -> "타사로 이전·상환됨";
            case RECEIPT_CANCELLED -> "입고 취소";
        };
    }
}
