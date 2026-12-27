package agentship.platform.catalog.infrastructure.repository.impl;

import agentship.platform.catalog.domain.model.CheckRoutesRecord;
import agentship.platform.catalog.domain.model.WorkflowGraphRecord;
import agentship.platform.catalog.domain.model.WorkflowNodeRecord;
import agentship.platform.catalog.domain.model.WorkflowRouteRecord;
import agentship.platform.catalog.domain.model.WorkflowStageRecord;
import agentship.platform.catalog.domain.repository.WorkflowRepository;
import agentship.platform.catalog.infrastructure.mapper.WorkflowMapper;
import agentship.platform.persistence.Parameters;
import agentship.platform.shared.model.record.ActorRecord;
import agentship.platform.web.exception.ApiException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class WorkflowRepositoryImpl implements WorkflowRepository {
    private final WorkflowMapper statements;

    WorkflowRepositoryImpl(WorkflowMapper statements) {
        this.statements = statements;
    }

    @Override
    public void save(UUID workflowId, WorkflowGraphRecord graph, ActorRecord actor) {
        Map<UUID, Long> agents = lockAgentVersions(graph, actor);
        Long version = statements.nextVersion(workflowId);
        var versionArgs = new Parameters("workflow", workflowId).with("version", version);
        statements.insertVersion(versionArgs.with("actor", actor.id()));
        int stageOrdinal = 0;
        for (WorkflowStageRecord stage : graph.stages()) {
            statements.insertStage(new Parameters(versionArgs).with("stage", stage.id())
                    .with("name", stage.name()).with("ordinal", ++stageOrdinal));
            int nodeOrdinal = 0;
            for (WorkflowNodeRecord node : stage.nodes()) {
                statements.insertNode(nodeArgs(versionArgs, node).with("stage", stage.id()).with("name", node.name())
                        .with("ordinal", ++nodeOrdinal).with("kind", node.type())
                        .with("purpose", node.purpose()).with("agentOrder", node.agentOrder()).with("collectRequirements", node.collectRequirements()));
            }
        }
        for (WorkflowStageRecord stage : graph.stages()) for (WorkflowNodeRecord node : stage.nodes()) {
            var args = nodeArgs(versionArgs, node);
            for (UUID dependency : node.dependencies()) {
                statements.insertDependency(args.with("dependency", dependency));
            }
            if (node.coordinatorId() != null) {
                saveRole(args, node, node.coordinatorId(), agents.get(node.coordinatorId()), "coordinator", 1);
                int ordinal = 0;
                for (UUID agent : node.agentIds()) saveRole(args, node, agent, agents.get(agent), "subagent", ++ordinal);
            }
            if (node.checkRoutes() != null) {
                var routes = node.checkRoutes();
                statements.insertCheck(args.with("pass", routes.passNodeId()).with("repair", routes.repairNodeId())
                        .with("repairLimit", routes.automaticRepairLimit()));
            }
        }
        // Checks must exist before route memberships because the membership foreign key is immediate.
        for (WorkflowStageRecord stage : graph.stages()) for (WorkflowNodeRecord node : stage.nodes()) {
            if (node.route() != null) {
                statements.insertRoute(nodeArgs(versionArgs, node).with("check", node.route().checkNodeId())
                        .with("outcome", node.route().outcome()));
            }
        }
        statements.seal(versionArgs);
    }

    private Map<UUID, Long> lockAgentVersions(WorkflowGraphRecord graph, ActorRecord actor) {
        var ids = graph.agentIds().stream().sorted(Comparator.comparing(UUID::toString)).toList();
        Map<UUID, Long> versions = new HashMap<>();
        for (UUID agent : ids) {
            var args = new Parameters("agent", agent).with("actor", actor.id());
            List<UUID> locked = statements.lockAgent(args);
            if (locked.isEmpty()) throw unavailableAgent();
            List<Long> visible = statements.visibleVersion(args);
            if (visible.isEmpty()) throw unavailableAgent();
            versions.put(agent, visible.getFirst());
        }
        Boolean session = statements.currentSession(actor.id(), actor.sessionId());
        if (!Boolean.TRUE.equals(session)) throw ApiException.unauthenticated();
        return versions;
    }

    private void saveRole(Parameters base, WorkflowNodeRecord node, UUID agent, long version, String role, int ordinal) {
        var args = new Parameters(base).with("agent", agent)
                .with("agentVersion", version).with("role", role);
        String access = statements.workspaceAccess(args);
        if ("legacy".equals(access)) {
            List<String> previous = statements.previousAccess(args);
            access = previous.isEmpty()
                    ? ("coordinator".equals(role) || java.util.Set.of("frontend", "backend", "repair").contains(node.purpose() == null ? "" : node.purpose()) ? "write" : "read_only")
                    : previous.getFirst();
        }
        if ("check".equals(node.type()) && "coordinator".equals(role)) access = "read_only";
        statements.insertRole(new Parameters(base).with("kind", node.type()).with("agent", agent)
                .with("agentVersion", version).with("role", role).with("ordinal", ordinal).with("workspaceAccess", access));
    }

    @Override
    public WorkflowGraphRecord read(UUID workflow, Long version) {
        if (version == null) return new WorkflowGraphRecord(List.of());
        var args = new Parameters("workflow", workflow).with("version", version);
        Map<UUID, List<UUID>> dependencies = new HashMap<>();
        statements.dependencies(args).forEach(row -> {
            UUID node = row.nodeId();
            dependencies.computeIfAbsent(node, ignored -> new ArrayList<>()).add(row.prerequisiteNodeId());
        });
        Map<UUID, UUID> coordinators = new HashMap<>();
        Map<UUID, List<UUID>> children = new HashMap<>();
        statements.roles(args).forEach(row -> {
            UUID node = row.nodeId();
            UUID agent = row.agentId();
            if (row.role().equals("coordinator")) coordinators.put(node, agent);
            else children.computeIfAbsent(node, ignored -> new ArrayList<>()).add(agent);
        });
        Map<UUID, CheckRoutesRecord> checks = new HashMap<>();
        statements.checks(args).forEach(row -> {
            checks.put(row.checkNodeId(), new CheckRoutesRecord(
                    row.passEntryNodeId(), row.repairEntryNodeId(),
                    row.automaticRepairLimit()));
        });
        Map<UUID, WorkflowRouteRecord> routes = new HashMap<>();
        statements.routes(args).forEach(row -> {
            routes.put(row.nodeId(), new WorkflowRouteRecord(
                    row.checkNodeId(), row.outcome()));
        });
        Map<UUID, List<WorkflowNodeRecord>> nodes = new LinkedHashMap<>();
        statements.nodes(args).forEach(row -> {
            UUID id = row.nodeId();
            boolean end = row.kind().equals("end");
            var node = new WorkflowNodeRecord(id, row.name(), row.kind(), row.purpose(), row.collectRequirements(),
                    dependencies.getOrDefault(id, List.of()), coordinators.get(id),
                    end ? null : children.getOrDefault(id, List.of()), row.agentOrder(), checks.get(id), routes.get(id));
            nodes.computeIfAbsent(row.stageId(), ignored -> new ArrayList<>()).add(node);
        });
        List<WorkflowStageRecord> stages = statements.stages(args).stream().map(row -> {
            UUID id = row.stageId();
            return new WorkflowStageRecord(id, row.name(), nodes.getOrDefault(id, List.of()));
        }).toList();
        return new WorkflowGraphRecord(stages);
    }

    private static Parameters nodeArgs(Parameters base, WorkflowNodeRecord node) {
        return new Parameters(base).with("node", node.id());
    }

    private static ApiException unavailableAgent() {
        return new ApiException(403, "AGENT_UNAVAILABLE", "The process contains an Agent that you do not have permission to use or does not exist. Please select again.");
    }
}
