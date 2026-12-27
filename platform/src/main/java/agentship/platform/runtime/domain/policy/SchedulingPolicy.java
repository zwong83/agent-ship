package agentship.platform.runtime.domain.policy;

import agentship.platform.runtime.domain.model.SchedulingActivationRecord;
import agentship.platform.runtime.domain.model.SchedulingNodeRecord;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class SchedulingPolicy {
    private SchedulingPolicy() {}

    public static SchedulingActivationRecord select(List<SchedulingNodeRecord> nodes, List<SchedulingNodeRecord> work, Set<UUID> checksUnderRepair) {
        Map<UUID, SchedulingNodeRecord> byId = new HashMap<>();
        nodes.forEach(node -> byId.put(node.id(), node));
        Map<UUID, List<SchedulingNodeRecord>> scopes = new LinkedHashMap<>();
        for (SchedulingNodeRecord node : work) {
            if (!node.settled() && routeOpen(node, byId)) {
                UUID scope = repairScope(node, byId, checksUnderRepair);
                scopes.computeIfAbsent(scope, key -> new ArrayList<>()).add(node);
            }
        }
        List<SchedulingNodeRecord> active = new ArrayList<>();
        List<SchedulingNodeRecord> ready = new ArrayList<>();
        for (var scope : scopes.values()) active.addAll(readyScope(scope, byId, checksUnderRepair, ready));
        return new SchedulingActivationRecord(active, ready);
    }

    private static List<SchedulingNodeRecord> readyScope(List<SchedulingNodeRecord> scope, Map<UUID, SchedulingNodeRecord> byId, Set<UUID> repairs, List<SchedulingNodeRecord> ready) {
        int stage = scope.stream().mapToInt(SchedulingNodeRecord::stage).min().orElseThrow();
        List<SchedulingNodeRecord> current = scope.stream().filter(node -> node.stage() == stage).toList();
        List<SchedulingNodeRecord> active = new ArrayList<>(current.stream().filter(SchedulingNodeRecord::active).toList());
        for (SchedulingNodeRecord node : current) {
            if (node.active() || !node.dependencies().stream().allMatch(id -> byId.get(id).settled()
                    || repairs.contains(id) && inRepairSubtree(node, id, byId))) continue;
            // A capped check remains a stage barrier, but it no longer competes for execution in this stage.
            if (!active.stream().filter(other -> !"limit_reached".equals(other.cycleState()))
                    .allMatch(other -> sharesCompletedDependency(node, other, byId))) continue;
            ready.add(node);
            active.add(node);
        }
        return active;
    }

    private static boolean routeOpen(SchedulingNodeRecord node, Map<UUID, SchedulingNodeRecord> byId) {
        for (var current = node; current != null && current.check() != null; current = byId.get(current.check())) {
            if (!current.route().equals(current.checkOutcome())) return false;
        }
        return true;
    }

    private static UUID repairScope(SchedulingNodeRecord node, Map<UUID, SchedulingNodeRecord> byId, Set<UUID> repairs) {
        for (var current = node; current != null && current.check() != null; current = byId.get(current.check())) {
            if ("repair".equals(current.route()) && repairs.contains(current.check())) return current.check();
        }
        return null;
    }

    private static boolean sharesCompletedDependency(SchedulingNodeRecord first, SchedulingNodeRecord second, Map<UUID, SchedulingNodeRecord> byId) {
        return first.dependencies().stream().anyMatch(id ->
                second.dependencies().contains(id) && "complete".equals(byId.get(id).state()));
    }

    public static boolean inRepairSubtree(SchedulingNodeRecord node, UUID check, Map<UUID, SchedulingNodeRecord> byId) {
        for (var current = node; current != null && current.check() != null; current = byId.get(current.check())) {
            if (check.equals(current.check())) return "repair".equals(current.route());
        }
        return false;
    }
}
