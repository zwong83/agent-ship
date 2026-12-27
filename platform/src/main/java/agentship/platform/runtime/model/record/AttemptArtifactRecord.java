package agentship.platform.runtime.model.record;

import java.sql.Timestamp;
import java.util.UUID;

public record AttemptArtifactRecord(UUID id, String kind, UUID runId, UUID nodeId, int wave, UUID attemptId,
        long requirementRevision, String mode, Timestamp createdAt, String title, String sourceRef,
        String providerRepositoryId, String workBranch, String commitId, String candidateRef, String testOutcome,
        byte[] contentDigest) {}
