package kr.co.unipoint.asset.project.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import kr.co.unipoint.asset.inventory.api.TransactionSourceLabels;
import org.springframework.stereotype.Component;

/** 고객 반품처럼 프로젝트가 출처인 처리의 출처 이름("코드 이름"). */
@Component
class ProjectSourceLabels implements TransactionSourceLabels {

    private final ProjectQueries queries;

    ProjectSourceLabels(ProjectQueries queries) {
        this.queries = queries;
    }

    @Override
    public String sourceType() {
        return "PROJECT";
    }

    @Override
    public Map<UUID, String> labels(Collection<UUID> sourceIds) {
        return sourceIds.isEmpty() ? Map.of() : queries.labels(sourceIds);
    }
}
