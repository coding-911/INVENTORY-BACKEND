package kr.co.unipoint.asset.cost.infrastructure.persistence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.co.unipoint.asset.cost.domain.CostChange;
import kr.co.unipoint.asset.cost.domain.CostChanges;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@link CostChanges}의 JdbcClient 구현. 한 요청의 이력을 INSERT 한 번으로 넣는다. */
@Repository
class JdbcCostChanges implements CostChanges {

    private final JdbcClient jdbc;

    JdbcCostChanges(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void saveAll(List<CostChange> changes) {
        if (changes.isEmpty()) {
            return;
        }
        List<String> rows = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < changes.size(); i++) {
            CostChange change = changes.get(i);
            rows.add("(:type%1$d, :target%1$d, :field%1$d, :old%1$d, :new%1$d, :reason%1$d, :actor%1$d)".formatted(i));
            params.put("type" + i, change.targetType());
            params.put("target" + i, change.targetId());
            params.put("field" + i, change.field());
            params.put("old" + i, change.oldValue());
            params.put("new" + i, change.newValue());
            params.put("reason" + i, change.reason());
            params.put("actor" + i, change.changedBy());
        }
        jdbc.sql("INSERT INTO cost.cost_changes (target_type, target_id, field_name, old_value, new_value, reason,"
                        + " changed_by) VALUES " + String.join(", ", rows))
                .params(params)
                .update();
    }
}
