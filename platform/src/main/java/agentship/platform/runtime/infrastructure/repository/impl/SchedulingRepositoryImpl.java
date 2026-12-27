package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.persistence.Parameters;
import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import agentship.platform.runtime.domain.repository.SchedulingRepository;
import agentship.platform.runtime.infrastructure.mapper.SchedulingMapper;
import agentship.platform.runtime.model.record.SchedulingCandidateRecord;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class SchedulingRepositoryImpl implements SchedulingRepository {
    private final SchedulingMapper statements;

    SchedulingRepositoryImpl(SchedulingMapper statements) {
        this.statements = statements;
    }

    @Override
    public List<SchedulingCandidateRecord> initializationCandidates(UUID device) {
        var candidates = statements.initializationCandidates(device);
        return candidates.stream().map(row -> new SchedulingCandidateRecord((UUID) row.get("id"), (UUID) row.get("requirement_id"))).toList();
    }

    @Override
    public void completeRun(Map<String, Object> run, SchedulingNodeRecord end) {
        statements.completeExecution(Map.of("execution", end.execution(), "revision", run.get("current_revision")));
        statements.completeRun(Map.of("run", run.get("id")));
    }

    @Override
    public void ready(SchedulingNodeRecord node) {
        statements.ready(Map.of("execution", node.execution()));
    }

    @Override
    public List<Map<String, Object>> roles(Map<String, Object> run, SchedulingNodeRecord node) {
        return statements.roles(Map.of("execution", node.execution(), "workflow", run.get("workflow_id"),
                "version", run.get("workflow_version"), "node", node.id()));
    }

    @Override
    public void nodeState(SchedulingNodeRecord node, String state) {
        statements.nodeState(Map.of("state", state, "execution", node.execution()));
    }

    @Override
    public String checkBlocker(Map<String, Object> run, SchedulingNodeRecord node) {
        return statements.checkBlocker(Map.of("run", run.get("id"), "node", node.id(), "wave", node.wave())).stream().findFirst().orElse(null);
    }

    @Override
    public void queue(Map<String, Object> run, SchedulingNodeRecord node, Map<String, Object> role, String kind) {
        UUID task = UUID.randomUUID();
        statements.queueTask(Map.ofEntries(Map.entry("task", task), Map.entry("run", run.get("id")),
                Map.entry("device", run.get("device_id")), Map.entry("execution", node.execution()),
                Map.entry("workflow", run.get("workflow_id")), Map.entry("version", run.get("workflow_version")),
                Map.entry("node", node.id()), Map.entry("agent", role.get("agent_id")),
                Map.entry("agentVersion", role.get("agent_version")), Map.entry("role", role.get("role")),
                Map.entry("kind", kind), Map.entry("revision", node.revision())));
        statements.queueAttempt(Map.of("task", task, "attempt", UUID.randomUUID(), "device", run.get("device_id")));
    }

    @Override
    public void updateRun(Map<String, Object> run, String state, String reason) {
        var args = new Parameters("run", run.get("id"))
                .with("state", state).with("reason", reason);
        statements.updateRun(args);
    }

    @Override
    public List<SchedulingNodeRecord> nodes(Map<String, Object> run) {
        var args = Map.of("workflow", run.get("workflow_id"), "version", run.get("workflow_version"), "run", run.get("id"));
        Map<UUID, List<UUID>> prerequisites = new LinkedHashMap<>();
        statements.prerequisites(args).forEach(row -> {
            prerequisites.computeIfAbsent(row.nodeId(), ignored -> new ArrayList<>())
                    .add(row.prerequisiteNodeId());
        });
        return statements.nodes(args).stream().map(row -> {
            UUID node = row.nodeId();
            return new SchedulingNodeRecord(node, row.id(), row.stageOrdinal(), row.wave(),
                    row.kind(), row.collectRequirements(), row.agentOrder(), row.state(),
                    row.requirementRevision(), row.checkNodeId(), row.outcome(),
                    row.checkOutcome(), row.cycleState(), prerequisites.getOrDefault(node, List.of()));
        }).toList();
    }
}
