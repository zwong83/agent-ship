package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.domain.model.PlannedGitOperationRecord;
import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.domain.repository.GitPreparationRepository;
import agentship.platform.runtime.infrastructure.entity.GitCompletionDO;
import agentship.platform.runtime.infrastructure.mapper.GitPreparationMapper;
import agentship.platform.runtime.model.record.GitObservationRecord;
import agentship.platform.runtime.model.record.GitOperationRecord;
import agentship.platform.runtime.model.record.GitRepositoryRecord;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class GitPreparationRepositoryImpl implements GitPreparationRepository {
    private final GitPreparationMapper statements;

    GitPreparationRepositoryImpl(GitPreparationMapper statements) {
        this.statements = statements;
    }

    @Override
    public GitOperationRecord ensure(UUID requirement, UUID run, String mode, PlannedGitOperationRecord planned) {
        var args = new Parameters("id", UUID.randomUUID()).with("key", planned.operationKey())
                .with("requirement", requirement).with("run", run).with("mode", mode)
                .with("provider", GitPlanPolicy.provider(mode)).with("effect", planned.effect()).with("target", planned.targetId());
        statements.createOperation(args);
        return statements.lockOperation(args);
    }

    @Override
    public UUID operationId(String key) {
        return statements.operationId(key);
    }

    @Override
    public Instant grantDeadline(UUID run, String effect, String target, UUID owner) {
        var grants = statements.grantDeadline(run, effect, target, owner);
        return grants.isEmpty() ? null : grants.getFirst();
    }

    @Override
    public void associateTask(UUID operation, UUID task) {
        statements.associateTask(operation, task);
    }

    @Override
    public void dispatch(UUID operation, UUID task, long epoch, Instant deadline) {
        statements.dispatch(task, epoch, Timestamp.from(deadline), operation);
    }

    @Override
    public boolean scopedToTask(UUID operation, UUID task) {
        return Boolean.TRUE.equals(statements.scopedToTask(operation, task));
    }

    @Override
    public List<UUID> successfulRepositories(UUID operation) {
        return statements.successfulRepositories(operation);
    }

    @Override
    public GitObservationRecord confirmedObservation(UUID operation) {
        return statements.confirmedObservation(operation);
    }

    @Override
    public GitObservationRecord observe(UUID operation, UUID task, String target, Instant at, String providerResult, GitObservationRecord value) {
        UUID evidence = UUID.randomUUID();
        var args = new Parameters("id", evidence).with("operation", operation).with("task", task)
                .with("outcome", value.outcome()).with("result", providerResult).with("repository", value.repository())
                .with("branch", value.branch()).with("commit", value.commit()).with("target", target)
                .with("observed", Timestamp.from(at));
        statements.insertEvidence(args);
        String next = switch (value.outcome()) {
            case "confirmed_success" -> "succeeded";
            case "confirmed_failure" -> "failed";
            default -> "unknown";
        };
        statements.observe(args.with("state", next));
        return value;
    }

    @Override
    public void markUnknown(UUID operation) {
        statements.markUnknown(operation);
    }

    @Override
    public GitRepositoryRecord ensureRepository(String provider, String providerId, String name, String branch) {
        var args = Map.of("id", UUID.randomUUID(), "provider", provider, "remote", providerId, "name", name, "branch", branch);
        statements.insertRepository(args);
        return statements.findRepository(args);
    }

    @Override
    public GitRepositoryRecord repository(UUID id) {
        return statements.repository(id);
    }

    @Override
    public void defaultBranch(UUID repository, String branch) {
        statements.defaultBranch(repository, branch);
    }

    @Override
    public void completeRun(UUID run, UUID repository, String base, String branch, String commit, String defaultBranch) {
        statements.completeRun(new GitCompletionDO(repository, base, branch, commit, defaultBranch, run));
    }

    @Override
    public void markPreparing(UUID run) {
        statements.markPreparing(run);
    }

    @Override
    public Map<String, Object> revision(UUID run, Object revision) {
        return statements.revision(Map.of("run", run, "revision", revision));
    }
}
