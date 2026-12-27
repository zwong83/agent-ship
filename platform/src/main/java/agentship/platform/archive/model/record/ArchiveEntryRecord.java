package agentship.platform.archive.model.record;

import java.time.Instant;
import java.util.UUID;

public record ArchiveEntryRecord(UUID artifact, UUID run, UUID approvedBy, Instant approvedAt, String state,
        Long epoch, Instant leaseUntil, String exportCommit, String reasonCode) {}
