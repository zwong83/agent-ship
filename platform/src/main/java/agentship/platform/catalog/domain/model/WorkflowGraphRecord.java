package agentship.platform.catalog.domain.model;

import agentship.platform.catalog.domain.exception.WorkflowValidationException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record WorkflowGraphRecord(List<WorkflowStageRecord> stages) {
    public void validate() {
        Map<UUID, LocatedNodeRecord> nodes = new LinkedHashMap<>();
        int endCount = 0;
        for (int stage = 0; stage < stages.size(); stage++) {
            for (WorkflowNodeRecord node : stages.get(stage).nodes()) {
                if (nodes.putIfAbsent(node.id(), new LocatedNodeRecord(node, stage)) != null) throw invalid("Duplicate node ID");
                if (node.type().equals("end")) endCount++;
            }
        }
        if (endCount != 1 || !stages.getLast().nodes().getLast().type().equals("end")) {
            throw invalid("There must be and only one end node at the end of the process");
        }
        for (LocatedNodeRecord located : nodes.values()) {
            WorkflowNodeRecord node = located.node();
            for (UUID dependency : node.dependencies()) {
                LocatedNodeRecord parent = nodes.get(dependency);
                if (parent == null || parent.node().type().equals("end")) throw invalid(node, "The dependent node does not exist or refers to the end node");
            }
            if (node.checkRoutes() != null) {
                requireEntry(nodes, node, node.checkRoutes().passNodeId(), "pass");
                requireEntry(nodes, node, node.checkRoutes().repairNodeId(), "repair");
            }
            if (node.route() != null) {
                LocatedNodeRecord check = nodes.get(node.route().checkNodeId());
                if (check == null || !check.node().type().equals("check") || check.node().id().equals(node.id())) {
                    throw invalid(node, "Conditional routes must reference other check nodes within the process");
                }
                if (node.route().outcome().equals("pass") && located.stage() < check.stage()) {
                    throw invalid(node, "Passing a route cannot go back to an earlier stage");
                }
            }
        }
        validateDependencies(nodes);
        for (LocatedNodeRecord located : nodes.values()) for (UUID dependency : located.node().dependencies()) {
            if (nodes.get(dependency).stage() > located.stage()) {
                throw invalid(located.node(), "Regular dependencies cannot point to later stages");
            }
        }
    }

    private static void requireEntry(Map<UUID, LocatedNodeRecord> nodes, WorkflowNodeRecord check, UUID id, String outcome) {
        LocatedNodeRecord entry = nodes.get(id);
        if (entry == null || entry.node().type().equals("end")) throw invalid(check, "Check that the route entry must be an execution node within the process");
        if (!new WorkflowRouteRecord(check.id(), outcome).equals(entry.node().route())) {
            throw invalid(check, "The ownership of the check route entrance is inconsistent with the check result");
        }
    }

    private static void validateDependencies(Map<UUID, LocatedNodeRecord> nodes) {
        Map<UUID, Set<UUID>> pending = new LinkedHashMap<>();
        Map<UUID, List<UUID>> successors = new HashMap<>();
        for (LocatedNodeRecord located : nodes.values()) {
            WorkflowNodeRecord node = located.node();
            Set<UUID> predecessors = new HashSet<>(node.dependencies());
            if (node.route() != null) predecessors.add(node.route().checkNodeId());
            pending.put(node.id(), predecessors);
            for (UUID predecessor : predecessors) successors.computeIfAbsent(predecessor, ignored -> new ArrayList<>()).add(node.id());
        }
        ArrayDeque<UUID> ready = new ArrayDeque<>();
        pending.forEach((id, predecessors) -> { if (predecessors.isEmpty()) ready.add(id); });
        Map<UUID, Map<UUID, String>> requiredRoutes = new HashMap<>();
        int visited = 0;
        while (!ready.isEmpty()) {
            UUID id = ready.removeFirst();
            WorkflowNodeRecord node = nodes.get(id).node();
            Map<UUID, String> requirements = new HashMap<>();
            if (node.route() != null) {
                requirements.putAll(requiredRoutes.get(node.route().checkNodeId()));
                requireOutcome(node, requirements, node.route().checkNodeId(), node.route().outcome());
            }
            Map<UUID, String> activation = Map.copyOf(requirements);
            for (UUID dependency : node.dependencies()) {
                for (var requirement : requiredRoutes.get(dependency).entrySet()) {
                    requireOutcome(node, requirements, requirement.getKey(), requirement.getValue());
                    if (requirement.getValue().equals("repair")
                            && !"repair".equals(activation.get(requirement.getKey()))) {
                        throw invalid(node, "The products of the repair route can only be used as regular dependencies on the same repair route.");
                    }
                }
            }
            requiredRoutes.put(id, requirements);
            visited++;
            for (UUID successor : successors.getOrDefault(id, List.of())) {
                if (pending.get(successor).remove(id) && pending.get(successor).isEmpty()) ready.add(successor);
            }
        }
        if (visited != nodes.size()) {
            UUID involved = pending.entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).findFirst().orElseThrow().getKey();
            throw invalid(nodes.get(involved).node(), "There are circular dependencies, please check node dependencies and conditional routes");
        }
    }

    private static void requireOutcome(WorkflowNodeRecord node, Map<UUID, String> required, UUID check, String outcome) {
        String previous = required.putIfAbsent(check, outcome);
        if (previous != null && !previous.equals(outcome)) {
            throw invalid(node, "Dependence requires mutually exclusive pass and repair routes at the same time, unable to meet product conditions");
        }
    }

    public Set<UUID> agentIds() {
        Set<UUID> ids = new HashSet<>();
        for (WorkflowStageRecord stage : stages) for (WorkflowNodeRecord node : stage.nodes()) {
            if (node.coordinatorId() != null) ids.add(node.coordinatorId());
            if (node.agentIds() != null) ids.addAll(node.agentIds());
        }
        return ids;
    }

    private static WorkflowValidationException invalid(String message) {
        return new WorkflowValidationException(message);
    }

    private static WorkflowValidationException invalid(WorkflowNodeRecord node, String message) {
        return new WorkflowValidationException("node\"" + node.name() + "”" + message,
                Map.of("nodeId", node.id().toString(), "nodeName", node.name()));
    }
}
