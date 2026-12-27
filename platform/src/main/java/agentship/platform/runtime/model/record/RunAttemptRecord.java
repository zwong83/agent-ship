package agentship.platform.runtime.model.record;

import java.util.UUID;

public record RunAttemptRecord(UUID taskId, UUID attemptId, int attemptNumber, String kind, String state,
        UUID nodeId, Integer wave, String roleKey, String displayName, Long inputRevision, boolean oldRevision,
        String reasonCode, String disposition, UUID[] artifactIds) {}
