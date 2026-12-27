package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.runtime.api.ArchiveRunRecord;
import agentship.platform.runtime.api.ArchiveRunRepository;
import agentship.platform.runtime.domain.repository.RunLockRepository;
import agentship.platform.runtime.infrastructure.mapper.RunLockMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class RunLockRepositoryImpl implements RunLockRepository, ArchiveRunRepository {
    private final RunLockMapper statements;

    RunLockRepositoryImpl(RunLockMapper statements) {
        this.statements = statements;
    }

    @Override
    public UUID requirementId(UUID run) {
        var requirements = statements.requirementId(run);
        return requirements.isEmpty() ? null : requirements.getFirst();
    }

    @Override
    public Map<String, Object> lock(UUID run, UUID requirement, boolean skipLocked) {
        var config = statements.lockConfiguration(requirement, skipLocked);
        if (config.isEmpty()) return null;
        return statements.lockRun(run);
    }

    @Override
    public ArchiveRunRecord lockArchiveRun(UUID run) {
        UUID requirement = requirementId(run);
        return requirement == null ? null : archiveRun(lock(run, requirement, false));
    }

    @Override
    public ArchiveRunRecord tryLockArchiveRun(UUID run, UUID requirement) {
        return archiveRun(lock(run, requirement, true));
    }

    @Override
    public boolean matchesFinalArtifact(UUID run, UUID artifact, String commit) {
        return Boolean.TRUE.equals(statements.matchesFinalArtifact(run, artifact, commit));
    }

    @Override
    public void archiveChanged(UUID run) {
        statements.archiveChanged(run);
    }

    private static ArchiveRunRecord archiveRun(Map<String, Object> row) {
        if (row == null) return null;
        return new ArchiveRunRecord((UUID) row.get("id"), (UUID) row.get("requirement_id"), (UUID) row.get("device_id"),
                (UUID) row.get("current_owner"), (UUID) row.get("initiator_id"), (String) row.get("state"),
                (String) row.get("mode"), (String) row.get("repository_name"),
                (String) row.get("provider_repository_id"), (String) row.get("base_commit"));
    }
}
