package agentship.platform.archive.model.record;

import java.time.Instant;
import java.util.UUID;

public record ArchiveSourceRowRecord(UUID artifactId, UUID runId, UUID approvedBy, Instant approvedAt,
        String state, Long epoch, Instant leaseUntil, String exportCommit, String reasonCode, String commitId,
        String sourceRef, byte[] contentDigest) {}
