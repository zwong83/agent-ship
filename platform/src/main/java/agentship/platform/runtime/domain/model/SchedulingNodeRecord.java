package agentship.platform.runtime.domain.model;

import java.util.List;
import java.util.UUID;

public record SchedulingNodeRecord(UUID id, UUID execution, int stage, int wave, String kind,
        boolean collectRequirements, String order, String state, long revision, UUID check, String route,
        String checkOutcome, String cycleState, List<UUID> dependencies) {
    public boolean settled() {
        return "complete".equals(state) || "skipped".equals(state);
    }

    public boolean active() {
        return !settled() && !"blocked".equals(state);
    }
}
