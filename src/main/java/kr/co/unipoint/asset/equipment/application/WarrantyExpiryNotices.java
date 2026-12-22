package kr.co.unipoint.asset.equipment.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import kr.co.unipoint.asset.admin.api.Notifications;
import kr.co.unipoint.asset.equipment.domain.ExpiringWarranty;
import kr.co.unipoint.asset.equipment.domain.Warranties;
import kr.co.unipoint.asset.user.api.StockOperators;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 보증 만료 알림 (#95). 매일 납품 완료·임시 설치 장비 중 만료가 30일 안에 든 보증을 찾아 {@code STOCK_OPERATE} 권한자마다 알림({@code
 * WARRANTY_EXPIRING})을 하나 만든다. 같은 보증·같은 만료일은 다시 알리지 않고, 만료일이 바뀌면 새로 알린다. 그날 새로 든 보증을 한 알림에 모은다(한 대면 그
 * 장비를, 여러 대면 보증 목록을 연다). 받을 사람이 없으면 알렸다고 남기지 않아 다음 날 다시 본다.
 */
@Component
public class WarrantyExpiryNotices {

    /** 만료 며칠 전부터 알리나(#95). */
    public static final int NOTICE_DAYS = 30;

    /** 알림 문구에 이름을 보일 장비 수. 나머지는 "외 N대". */
    private static final int LISTED = 10;

    private final Clock clock;
    private final Warranties warranties;
    private final StockOperators stockOperators;
    private final ObjectProvider<Notifications> notifications;

    WarrantyExpiryNotices(
            Clock clock,
            Warranties warranties,
            StockOperators stockOperators,
            ObjectProvider<Notifications> notifications) {
        this.clock = clock;
        this.warranties = warranties;
        this.stockOperators = stockOperators;
        this.notifications = notifications;
    }

    /**
     * 매일 아침. 정합성 점검(4시)이 끝난 뒤 돈다. 개발 PC(local)는 밤에 꺼져 있어 10분마다 돈다(같은 보증은 다시 알리지 않으므로 여러 번 돌아도
     * 같다). {@link #run}을 안에서 부르므로 트랜잭션을 여기서 연다.
     */
    @Scheduled(cron = "${asset.warranty.notice-cron:0 0 5 * * *}", zone = "Asia/Seoul")
    @Transactional
    public void daily() {
        run();
    }

    /** 새로 알린 보증 수. 여러 서버가 함께 돌아도 잠근 행은 건너뛰므로 한 번만 알린다. */
    @Transactional
    public int run() {
        LocalDate today = LocalDate.now(clock);
        List<ExpiringWarranty> due = warranties.lockExpiring(today, today.plusDays(NOTICE_DAYS));
        List<UUID> recipients = stockOperators.stockOperatorIds();
        Notifications sender = notifications.getIfAvailable();
        if (due.isEmpty() || recipients.isEmpty() || sender == null) {
            return 0;
        }
        UUID target = due.size() == 1 ? due.getFirst().equipmentId() : null;
        String message = message(due);
        recipients.forEach(r -> sender.warrantyExpiring(r, target, due.size(), message));
        warranties.markNotified(due.stream().map(ExpiringWarranty::warrantyId).toList());
        return due.size();
    }

    /** 만료일이 이른 것부터 "0123 SN-1 2027-01-05 만료" 식으로, 10대가 넘으면 "외 N대". */
    private static String message(List<ExpiringWarranty> due) {
        String listed = due.stream()
                .limit(LISTED)
                .map(w -> w.itemCode() + " " + (w.serialNo() == null ? "시리얼 미확인" : w.serialNo()) + " " + w.endDate()
                        + " 만료")
                .collect(Collectors.joining(", "));
        return due.size() > LISTED ? listed + " 외 " + (due.size() - LISTED) + "대" : listed;
    }
}
