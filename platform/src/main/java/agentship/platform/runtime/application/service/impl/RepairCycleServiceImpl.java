package agentship.platform.runtime.application.service.impl;

import agentship.platform.runtime.application.service.RepairCycleService;
import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.domain.policy.SchedulingPolicy;
import agentship.platform.runtime.domain.repository.RepairRepository;
import agentship.platform.runtime.model.record.TaskContextRecord;
import agentship.platform.web.RequestFields;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** All mutations in this component run under the configuration and run locks. */
@Service
public class RepairCycleServiceImpl implements RepairCycleService {
    private final RepairRepository store;

    RepairCycleServiceImpl(RepairRepository store) {
        this.store = store;
    }

    @Override
    public void activate(Map<String, Object> run) {
        for (var check : store.eligibleChecks((UUID) run.get("id"))) {
            UUID node = (UUID) check.get("check_node_id");
            int count = ((Number) check.get("automatic_repair_count")).intValue();
            int limit = ((Number) check.get("automatic_repair_limit")).intValue();
            if (count >= limit) {
                store.limitReached(run, node);
            } else {
                startRound(run, node, null);
            }
        }
    }

    @Override
    public void manualRepair(Map<String, Object> lockedRun, UUID check, UUID actor) {
        requireState(lockedRun, check, "limit_reached");
        if (actor == null) throw new IllegalArgumentException("Manual repair requires the authorized actor");
        startRound(lockedRun, check, actor);
    }

    @Override
    public void manualRecheck(Map<String, Object> lockedRun, UUID check) {
        requireState(lockedRun, check, "unresolved");
        Integer sourceRound = store.recheckSource(lockedRun, check);
        nextCheck(lockedRun, check, sourceRound);
    }

    @Override
    public void stop(Map<String, Object> lockedRun, UUID check) {
        requireState(lockedRun, check, "limit_reached");
        store.stop(lockedRun, check);
    }

    private void requireState(Map<String, Object> run, UUID check, String state) {
        boolean available = run.get("finished_at") == null && store.actionAvailable(run, check, state);
        if (!available) throw RequestFields.conflict("CHECK_ACTION_UNAVAILABLE", "The current inspection status does not allow this operation");
    }

    private void startRound(Map<String, Object> run, UUID check, UUID actor) {
        int inserted = store.startRound(run, check, actor);
        if (inserted != 1) throw RequestFields.conflict("CHECK_ACTION_UNAVAILABLE", "The current inspection is scheduled for repair or the status has changed");
        resetUsedRoute(run, check);
    }

    private void resetUsedRoute(Map<String, Object> run, UUID check) {
        var used = store.usedRoute(run, check);
        for (var row : used) {
            UUID node = (UUID) row.get("node_id");
            int wave = ((Number) row.get("wave")).intValue() + 1;
            store.newExecution(run, node, wave, "blocked");
            if ("check".equals(row.get("kind"))) store.pendingCheck(run, node, wave, null);
        }
    }

    @Override
    public Set<UUID> activeChecks(Map<String, Object> run) {
        return store.activeRounds((UUID) run.get("id")).stream()
                .map(row -> (UUID) row.get("check_node_id")).collect(Collectors.toSet());
    }

    @Override
    public void finishSettledRounds(Map<String, Object> run, List<SchedulingNodeRecord> nodes) {
        var byId = new java.util.HashMap<UUID, SchedulingNodeRecord>();
        nodes.forEach(node -> byId.put(node.id(), node));
        for (var round : store.activeRounds((UUID) run.get("id"))) {
            UUID check = (UUID) round.get("check_node_id");
            var members = nodes.stream().filter(node -> SchedulingPolicy.inRepairSubtree(node, check, byId)).toList();
            if (members.isEmpty() || members.stream().anyMatch(node -> !node.settled())) continue;
            int number = ((Number) round.get("round_number")).intValue();
            store.finishRound(run, check, number);
            nextCheck(run, check, number);
        }
    }

    @Override
    public void onClaim(TaskContextRecord context) {
        store.markClaimed(context.run(), (UUID) context.attempt().get("node_id"));
    }

    private void nextCheck(Map<String, Object> run, UUID check, Integer round) {
        int wave = store.nextWave(run, check);
        store.newExecution(run, check, wave, "blocked");
        store.pendingCheck(run, check, wave, round);
    }
}
