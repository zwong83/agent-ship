package agentship.platform.runtime.model.record;

import java.sql.Timestamp;
import java.util.UUID;

public record AgentArtifactRecord(UUID id, String kind, String title, UUID runId, UUID nodeId, int wave,
        UUID attemptId, long requirementRevision, String mode, Timestamp createdAt, String sourceRef,
        String commitId, String providerRepositoryId, String workBranch, byte[] contentDigest) {}
