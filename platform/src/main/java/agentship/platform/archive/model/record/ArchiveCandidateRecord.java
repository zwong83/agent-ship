package agentship.platform.archive.model.record;

import java.util.UUID;

public record ArchiveCandidateRecord(UUID artifact, UUID run, UUID requirement) {}
