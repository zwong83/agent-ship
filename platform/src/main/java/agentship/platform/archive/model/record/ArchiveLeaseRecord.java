package agentship.platform.archive.model.record;

import java.time.Instant;

public record ArchiveLeaseRecord(long epoch, Instant deadline) {}
