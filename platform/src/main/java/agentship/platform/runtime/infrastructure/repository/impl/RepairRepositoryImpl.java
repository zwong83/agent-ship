package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.domain.repository.RepairRepository;
import agentship.platform.runtime.infrastructure.mapper.RepairMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class RepairRepositoryImpl implements RepairRepository {
    private final RepairMapper statements;

    RepairRepositoryImpl(RepairMapper statements) {
        this.statements = statements;
    }

    @Override
    public List<Map<String, Object>> eligibleChecks(UUID run) {
        return statements.eligibleChecks(run);
    }

    @Override
    public void limitReached(Map<String, Object> run, UUID node) {
        statements.limitReached(args(run, node));
    }

    @Override
    public Integer recheckSource(Map<String, Object> run, UUID check) {
        return statements.recheckSource(args(run, check));
    }

    @Override
    public void stop(Map<String, Object> run, UUID check) {
        var args = args(run, check);
        statements.stopRun(args);
        statements.stopCycle(args);
        statements.stopRound(args);
        statements.stopExecution(args);
        statements.cancelAttempts(args);
    }

    @Override
    public boolean actionAvailable(Map<String, Object> run, UUID check, String state) {
        return Boolean.TRUE.equals(statements.actionAvailable(args(run, check).with("state", state)));
    }

    @Override
    public int startRound(Map<String, Object> run, UUID check, UUID actor) {
        boolean manual = actor != null;
        var args = args(run, check).with("actor", actor).with("manual", manual)
                .with("kind", manual ? "manual" : "automatic");
        return statements.startRound(args);
    }

    @Override
    public List<Map<String, Object>> usedRoute(Map<String, Object> run, UUID check) {
        return statements.usedRoute(args(run, check));
    }

    @Override
    public List<Map<String, Object>> activeRounds(UUID run) {
        return statements.activeRounds(run);
    }

    @Override
    public void finishRound(Map<String, Object> run, UUID check, int number) {
        statements.finishRound(args(run, check).with("round", number));
    }

    @Override
    public void markClaimed(Map<String, Object> run, UUID node) {
        var args = args(run, node);
        statements.markClaimed(args);
    }

    @Override
    public int nextWave(Map<String, Object> run, UUID check) {
        return statements.nextWave(args(run, check));
    }

    @Override
    public void newExecution(Map<String, Object> run, UUID node, int wave, String state) {
        statements.newExecution(args(run, node).with("id", UUID.randomUUID()).with("wave", wave).with("state", state));
    }

    @Override
    public void pendingCheck(Map<String, Object> run, UUID node, int wave, Integer round) {
        var args = args(run, node).with("wave", wave).with("round", round);
        statements.pendingCycle(args);
        statements.pendingWave(args);
    }

    private Parameters args(Map<String, Object> run, UUID check) {
        return new Parameters("run", run.get("id")).with("check", check)
                .with("workflow", run.get("workflow_id")).with("version", run.get("workflow_version"))
                .with("revision", run.get("current_revision"));
    }
}
