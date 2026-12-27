package agentship.platform.runtime.domain.repository;

import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.model.record.SchedulingCandidateRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface SchedulingRepository {
    List<SchedulingCandidateRecord> initializationCandidates(UUID device);
    List<SchedulingNodeRecord> nodes(Map<String, Object> run);
    void completeRun(Map<String, Object> run, SchedulingNodeRecord end);
    void ready(SchedulingNodeRecord node);
    List<Map<String, Object>> roles(Map<String, Object> run, SchedulingNodeRecord node);
    void nodeState(SchedulingNodeRecord node, String state);
    String checkBlocker(Map<String, Object> run, SchedulingNodeRecord node);
    void queue(Map<String, Object> run, SchedulingNodeRecord node, Map<String, Object> role, String kind);
    void updateRun(Map<String, Object> run, String state, String reason);
}
