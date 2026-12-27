package agentship.platform.runtime.domain.repository;

import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.model.record.TaskContextRecord;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface AgentTaskRepository {
    boolean claimable(TaskContextRecord context);
    void pinRevision(TaskContextRecord context);
    Map<String, Object> dispatchDetails(UUID task);
    List<UUID> dependencies(Map<String, Object> run, Object node);
    List<Map<String, Object>> upstream(TaskContextRecord context);
    List<Map<String, Object>> siblings(TaskContextRecord context);
    void pinCheckCandidate(TaskContextRecord context, Map<String, Object> node, Map<String, Object> candidate);
    Map<String, Object> checkCandidate(TaskContextRecord context, Object node, Object wave);
    void progress(TaskContextRecord context, String thread, String checkpoint);
    UUID saveArtifact(TaskContextRecord context, String kind, String title, String source, byte[] digest, String commit);
    void recordCheck(TaskContextRecord context, SchedulingNodeRecord node, String outcome, String commit, String version, String reason, UUID artifact);
    void skipRepairBranch(TaskContextRecord context, SchedulingNodeRecord node);
    boolean hasDescription(TaskContextRecord context);
    void fail(TaskContextRecord context, String code);
    void awaitReply(TaskContextRecord context);
    void nodeState(TaskContextRecord context, String state);
}
