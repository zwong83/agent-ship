package agentship.platform.archive.infrastructure.repository.impl;

import agentship.platform.archive.domain.repository.ArchiveRepository;
import agentship.platform.archive.infrastructure.mapper.ArchiveMapper;
import agentship.platform.archive.model.record.ArchiveCandidateRecord;
import agentship.platform.archive.model.record.ArchiveEntryRecord;
import agentship.platform.archive.model.record.ArchiveLeaseRecord;
import agentship.platform.archive.model.record.ArchiveSourceRecord;
import agentship.platform.persistence.Parameters;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class ArchiveRepositoryImpl implements ArchiveRepository {
    private final ArchiveMapper statements;

    ArchiveRepositoryImpl(ArchiveMapper statements) {
        this.statements = statements;
    }

    @Override
    public boolean approve(UUID artifact, UUID run, UUID device, UUID actor, Instant retryApproval) {
        return statements.approve(new Parameters("artifact", artifact).with("run", run).with("device", device)
                .with("actor", actor).with("retryAt", retryApproval == null ? null : retryApproval.toString())) == 1;
    }

    @Override
    public void auditApproval(UUID artifact, UUID run, UUID actor, String requestId) {
        statements.auditApproval(UUID.randomUUID(), requestId, actor, run, artifact);
    }

    @Override
    public ArchiveEntryRecord read(UUID artifact) {
        return statements.read(artifact);
    }

    @Override
    public List<ArchiveEntryRecord> readVisible(UUID run, Set<UUID> visibleArtifacts) {
        if (visibleArtifacts.isEmpty()) return List.of();
        return statements.readVisible(run, visibleArtifacts);
    }

    @Override
    public List<ArchiveCandidateRecord> candidates(UUID device) {
        return statements.candidates(device);
    }

    @Override
    public ArchiveSourceRecord lockSource(UUID artifact, UUID device) {
        var rows = statements.lockSource(artifact, device).stream().map(row -> new ArchiveSourceRecord(new ArchiveEntryRecord(row.artifactId(), row.runId(), row.approvedBy(),
                row.approvedAt(), row.state(), row.epoch(), row.leaseUntil(), row.exportCommit(), row.reasonCode()),
                row.commitId(), row.sourceRef(), row.contentDigest())).toList();
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Override
    public ArchiveLeaseRecord lease(UUID artifact) {
        return statements.lease(artifact);
    }

    @Override
    public UUID ownedRun(UUID artifact, UUID device) {
        var rows = statements.ownedRun(artifact, device);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @Override
    public ArchiveEntryRecord lockOwned(UUID artifact, UUID device) {
        return statements.lockOwned(artifact, device);
    }

    @Override
    public void pinCommit(UUID artifact, String commit) {
        statements.pinCommit(commit, artifact);
    }

    @Override
    public void failed(UUID artifact, String reason) {
        statements.failed(reason, artifact);
    }

    @Override
    public void unknown(UUID artifact) {
        statements.unknown(artifact);
    }

    @Override
    public void succeeded(UUID artifact) {
        statements.succeeded(artifact);
    }
}
