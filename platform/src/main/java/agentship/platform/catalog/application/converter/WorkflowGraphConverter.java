package agentship.platform.catalog.application.converter;

import agentship.platform.catalog.domain.exception.WorkflowValidationException;
import agentship.platform.catalog.domain.model.CheckRoutesRecord;
import agentship.platform.catalog.domain.model.WorkflowGraphRecord;
import agentship.platform.catalog.domain.model.WorkflowNodeRecord;
import agentship.platform.catalog.domain.model.WorkflowRouteRecord;
import agentship.platform.catalog.domain.model.WorkflowStageRecord;
import agentship.platform.web.exception.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class WorkflowGraphConverter {
    private WorkflowGraphConverter() {}

    public static WorkflowGraphRecord parse(JsonNode data) {
        fields(data, Set.of("stages"), "process");
        List<WorkflowStageRecord> stages = new ArrayList<>();
        Set<UUID> stageIds = new HashSet<>();
        for (JsonNode rawStage : array(data.get("stages"), "Stage")) {
            fields(rawStage, Set.of("id", "name", "nodes"), "Stage");
            UUID stageId = uuid(rawStage.get("id"), "stage identification");
            if (!stageIds.add(stageId)) throw invalid("Duplicate stage identifier");
            List<WorkflowNodeRecord> nodes = new ArrayList<>();
            for (JsonNode rawNode : array(rawStage.get("nodes"), "Node")) nodes.add(parseNode(rawNode));
            if (nodes.isEmpty()) throw invalid("Add at least one node per stage");
            stages.add(new WorkflowStageRecord(stageId, name(rawStage.get("name"), "Stage name"), List.copyOf(nodes)));
        }
        if (stages.isEmpty()) throw invalid("Add at least one stage and set an end node at the end");
        var graph = new WorkflowGraphRecord(List.copyOf(stages));
        try {
            graph.validate();
        } catch (WorkflowValidationException invalid) {
            throw new ApiException(400, "INVALID_REQUEST", invalid.getMessage(), invalid.details());
        }
        return graph;
    }

    private static WorkflowNodeRecord parseNode(JsonNode raw) {
        fields(raw, Set.of("id", "name", "type", "purpose", "dependencies", "coordinatorId", "agentIds",
                "agentOrder", "checkRoutes", "route", "publication", "collectRequirements"), "Node");
        UUID id = uuid(raw.get("id"), "Node ID");
        String name = name(raw.get("name"), "Node name");
        String type = choice(raw.get("type"), Set.of("work", "check", "publish", "end"), "Node type");
        if (type.equals("publish") || raw.has("publication")) {
            throw invalid("The current development version does not support official release nodes and release targets.");
        }
        List<UUID> dependencies = ids(raw.get("dependencies"), "Dependency node").stream()
                .sorted(java.util.Comparator.comparing(UUID::toString)).toList();
        if (raw.has("collectRequirements") && !raw.get("collectRequirements").isBoolean()) throw invalid("Gather requirement details must be true or false");
        if (type.equals("end")) {
            if (raw.has("coordinatorId") || raw.has("agentOrder") || raw.has("purpose") || raw.path("collectRequirements").asBoolean(false)
                    || raw.has("checkRoutes") || raw.has("route")
                    || (raw.has("agentIds") && !ids(raw.get("agentIds"), "Sub-agent").isEmpty())) {
                throw invalid("The end node is only marked as completed and cannot be configured with agents, requirement gathering or conditional routes.");
            }
            return new WorkflowNodeRecord(id, name, type, null, false, dependencies, null, null, null, null, null);
        }
        String purpose = raw.has("purpose") ? choice(raw.get("purpose"),
                Set.of("requirement", "product", "frontend", "backend", "test", "repair", "other"), "Node purpose") : null;
        boolean collectRequirements = raw.has("collectRequirements") ? raw.get("collectRequirements").booleanValue() : "requirement".equals(purpose);
        UUID coordinator = uuid(raw.get("coordinatorId"), "Coordinator");
        List<UUID> agents = raw.has("agentIds") ? ids(raw.get("agentIds"), "Sub-agent") : List.of();
        if (agents.contains(coordinator)) throw invalid("Coordinating Agent and sub-Agent cannot be duplicated");
        String order = raw.has("agentOrder") ? choice(raw.get("agentOrder"), Set.of("parallel", "serial"), "Agent order") : "parallel";
        CheckRoutesRecord routes = null;
        if (type.equals("check")) {
            JsonNode value = raw.get("checkRoutes");
            fields(value, Set.of("passNodeId", "repairNodeId", "automaticRepairLimit"), "Check route");
            UUID pass = uuid(value.get("passNodeId"), "via route entrance");
            UUID repair = uuid(value.get("repairNodeId"), "Route entrance needs to be repaired");
            JsonNode limit = value.get("automaticRepairLimit");
            if (limit == null || !limit.isIntegralNumber() || !limit.canConvertToInt() || limit.intValue() < 0) {
                throw invalid("The upper limit of automatic repair must be an integer greater than or equal to 0");
            }
            if (pass.equals(repair) || pass.equals(id) || repair.equals(id)) throw invalid("Check that the two routes must point to different other execution nodes");
            routes = new CheckRoutesRecord(pass, repair, limit.intValue());
        } else if (raw.has("checkRoutes")) {
            throw invalid("Only check nodes can configure conditional routes");
        }
        WorkflowRouteRecord route = null;
        if (raw.has("route")) {
            JsonNode value = raw.get("route");
            fields(value, Set.of("checkNodeId", "outcome"), "Route ownership");
            route = new WorkflowRouteRecord(uuid(value.get("checkNodeId"), "route check node"),
                    choice(value.get("outcome"), Set.of("pass", "repair"), "route results"));
        }
        return new WorkflowNodeRecord(id, name, type, purpose, collectRequirements, dependencies, coordinator, agents, order, routes, route);
    }

    private static void fields(JsonNode value, Set<String> allowed, String label) {
        if (value == null || !value.isObject()) throw invalid(label + "Incomplete configuration");
        value.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) throw invalid(label + "Contains unsupported fields");
        });
    }

    private static JsonNode array(JsonNode value, String label) {
        if (value == null || !value.isArray()) throw invalid(label + "Must be a list");
        return value;
    }

    private static List<UUID> ids(JsonNode value, String label) {
        List<UUID> result = new ArrayList<>();
        Set<UUID> unique = new HashSet<>();
        for (JsonNode item : array(value, label)) {
            UUID id = uuid(item, label);
            if (!unique.add(id)) throw invalid(label + "Identity duplicate");
            result.add(id);
        }
        return List.copyOf(result);
    }

    private static UUID uuid(JsonNode value, String label) {
        if (value == null || !value.isTextual()) throw invalid(label + "invalid");
        try {
            UUID id = UUID.fromString(value.textValue());
            if (!id.toString().equalsIgnoreCase(value.textValue())) throw invalid(label + "invalid");
            return id;
        } catch (IllegalArgumentException invalidId) {
            throw invalid(label + "invalid");
        }
    }

    private static String name(JsonNode value, String label) {
        if (value == null || !value.isTextual() || value.textValue().isBlank()
                || value.textValue().indexOf(0) >= 0
                || value.textValue().codePointCount(0, value.textValue().length()) > 120) {
            throw invalid(label + "Cannot be empty and can be up to 120 characters");
        }
        return value.textValue().strip();
    }

    private static String choice(JsonNode value, Set<String> allowed, String label) {
        if (value == null || !value.isTextual() || !allowed.contains(value.textValue())) throw invalid(label + "invalid");
        return value.textValue();
    }

    private static ApiException invalid(String message) {
        return new ApiException(400, "INVALID_REQUEST", message);
    }
}
