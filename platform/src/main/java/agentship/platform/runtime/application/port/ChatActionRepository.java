package agentship.platform.runtime.application.port;

import agentship.platform.catalog.api.RequirementContentRecord;
import agentship.platform.runtime.model.record.NodeTargetRecord;
import agentship.platform.runtime.model.record.RequirementRevisionRecord;
import java.util.Map;
import java.util.UUID;

public interface ChatActionRepository {
    boolean send(NodeTargetRecord node, UUID actor, String role, String text, UUID message);
    boolean resolve(UUID run, UUID question, UUID actor, boolean reply, String text);
    Map<String, Object> failedRole(UUID run, UUID task);
    void retryRole(UUID task, long attemptNumber, UUID nextAttempt);
    void skipRole(UUID task, long attemptNumber, UUID actor);
    void resumeExecution(UUID execution);
    Map<String, Object> activeRequirement(NodeTargetRecord node);
    RequirementContentRecord proposal(RequirementRevisionRecord revision, UUID proposal);
    void addProposal(RequirementRevisionRecord revision, UUID proposal, RequirementContentRecord content);
    void confirmProposal(RequirementRevisionRecord revision, UUID proposal);
    void recordRevision(RequirementRevisionRecord revision, RequirementContentRecord content);
    void rejectStaleProposals(RequirementRevisionRecord revision);
    boolean canRerun(NodeTargetRecord node);
    void rerun(NodeTargetRecord node);
}
