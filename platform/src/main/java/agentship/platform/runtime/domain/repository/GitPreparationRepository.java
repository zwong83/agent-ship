package agentship.platform.runtime.domain.repository;

import agentship.platform.runtime.domain.model.PlannedGitOperationRecord;
import agentship.platform.runtime.model.record.GitObservationRecord;
import agentship.platform.runtime.model.record.GitOperationRecord;
import agentship.platform.runtime.model.record.GitRepositoryRecord;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface GitPreparationRepository {
    GitOperationRecord ensure(UUID requirement, UUID run, String mode, PlannedGitOperationRecord operation);
    UUID operationId(String key);
    Instant grantDeadline(UUID run, String effect, String target, UUID owner);
    void associateTask(UUID operation, UUID task);
    void dispatch(UUID operation, UUID task, long epoch, Instant deadline);
    boolean scopedToTask(UUID operation, UUID task);
    List<UUID> successfulRepositories(UUID operation);
    GitObservationRecord confirmedObservation(UUID operation);
    GitObservationRecord observe(UUID operation, UUID task, String target, Instant at, String providerResult, GitObservationRecord observation);
    void markUnknown(UUID operation);
    GitRepositoryRecord ensureRepository(String provider, String providerId, String name, String defaultBranch);
    GitRepositoryRecord repository(UUID id);
    void defaultBranch(UUID repository, String branch);
    void completeRun(UUID run, UUID repository, String base, String branch, String commit, String defaultBranch);
    void markPreparing(UUID run);
    Map<String, Object> revision(UUID run, Object revision);
}
