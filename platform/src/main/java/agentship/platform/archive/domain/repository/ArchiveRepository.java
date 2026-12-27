package agentship.platform.archive.domain.repository;

import agentship.platform.archive.model.record.ArchiveCandidateRecord;
import agentship.platform.archive.model.record.ArchiveEntryRecord;
import agentship.platform.archive.model.record.ArchiveLeaseRecord;
import agentship.platform.archive.model.record.ArchiveSourceRecord;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface ArchiveRepository {
    boolean approve(UUID artifact, UUID run, UUID device, UUID actor, Instant retryApproval);
    void auditApproval(UUID artifact, UUID run, UUID actor, String requestId);
    ArchiveEntryRecord read(UUID artifact);
    List<ArchiveEntryRecord> readVisible(UUID run, Set<UUID> visibleArtifacts);
    List<ArchiveCandidateRecord> candidates(UUID device);
    ArchiveSourceRecord lockSource(UUID artifact, UUID device);
    ArchiveLeaseRecord lease(UUID artifact);
    UUID ownedRun(UUID artifact, UUID device);
    ArchiveEntryRecord lockOwned(UUID artifact, UUID device);
    void pinCommit(UUID artifact, String commit);
    void failed(UUID artifact, String reason);
    void unknown(UUID artifact);
    void succeeded(UUID artifact);
}
