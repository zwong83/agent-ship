package agentship.platform.runtime.application.service;

import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.model.record.TaskContextRecord;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public interface RepairCycleService {
    void activate(Map<String, Object> run);

    void manualRepair(Map<String, Object> lockedRun, UUID check, UUID actor);

    void manualRecheck(Map<String, Object> lockedRun, UUID check);

    void stop(Map<String, Object> lockedRun, UUID check);

    Set<UUID> activeChecks(Map<String, Object> run);

    void finishSettledRounds(Map<String, Object> run, List<SchedulingNodeRecord> nodes);

    void onClaim(TaskContextRecord context);
}
