package kr.co.unipoint.asset.admin.application;

import kr.co.unipoint.asset.admin.api.IntegrityChecks;
import kr.co.unipoint.asset.admin.domain.IntegrityCheck;
import kr.co.unipoint.asset.admin.domain.IntegrityResults;
import kr.co.unipoint.asset.admin.domain.Notification;
import kr.co.unipoint.asset.admin.domain.NotificationRepository;
import kr.co.unipoint.asset.user.api.Auditors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 정합성 점검 (INV-78, 가이드 O5, 불변 조건 10절). 매일 새벽 4시와 월 마감 직전에, 그리고 {@code AUDIT_VIEW} 권한자가 바로잡은 뒤 지금 돌린다. 결과는 손으로 닫지
 * 않는다: 다음 점검에서 더 이상 걸리지 않으면 해결된다.
 */
@Service
public class IntegrityCheckService implements IntegrityChecks {

    private final IntegrityResults results;
    private final IntegrityResultQueries queries;
    private final NotificationRepository notifications;
    private final Auditors auditors;

    IntegrityCheckService(
            IntegrityResults results,
            IntegrityResultQueries queries,
            NotificationRepository notifications,
            Auditors auditors) {
        this.results = results;
        this.queries = queries;
        this.notifications = notifications;
        this.auditors = auditors;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RunResult run() {
        results.lockRun();
        long newCount = 0;
        for (IntegrityCheck check : IntegrityCheck.values()) {
            newCount += results.record(check);
        }
        long resolvedCount = results.resolveMissing();
        long openCount = results.openCount();
        if (newCount > 0) {
            for (var auditor : auditors.auditorIds()) {
                notifications.save(Notification.integrityAlert(auditor, newCount, openCount));
            }
        }
        return new RunResult(openCount, newCount, resolvedCount);
    }

    /** 매일 새벽 점검. 중복 요청 키 지우기(3시 30분)와 겹치지 않게 4시에 돈다. {@link #run}을 안에서 부르므로 트랜잭션을 여기서 연다. */
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public void daily() {
        run();
    }

    @Override
    @Transactional(readOnly = true)
    public long openCount() {
        return results.openCount();
    }

    /** 최근에 걸린 것부터. */
    @Transactional(readOnly = true)
    public Page<IntegrityResultView> list(IntegrityResultFilter filter, Pageable pageable) {
        return queries.findPage(filter, pageable);
    }
}
